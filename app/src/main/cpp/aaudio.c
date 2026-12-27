#include "aaudio.h"
#include "continuity.h"
#include "playback_clock.h"

#include <aaudio/AAudio.h>
#include <android/log.h>
#include <jni.h>
#include <math.h>
#include <errno.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#define TAG "PortalPlayback"
#define CHUNK 1024
#define QUEUE_FRAMES 2880 // At most 60 ms of recent stereo PCM during a route change.
static atomic_int preferred_port;
static atomic_int gain_q15 = 32768;

// Optional per-session correction for sources whose audio is already ahead.
// Only the SDK polling thread accesses this FIFO. Use monotonic arrival times
// so pauses in the source never turn into additional delay.
#define DELAY_SLOTS 256
#define SLOT_FRAMES 480
struct delayed_block {
    int64_t received;
    int frames;
    int16_t pcm[SLOT_FRAMES*2];
};
struct delay_queue {
    int head, count, port;
    int64_t last_tick;
    struct delayed_block blocks[DELAY_SLOTS];
};

struct aaudio {
    atomic_int delay_ms;
    struct delay_queue *delay;
    AAudioStream *stream;
    int32_t requested, timeouts, xruns;
    struct continuity history;
    int64_t observed_read, observed_ms, fill_after;
    int discontinuity;
    struct playback_clock clock;
    int64_t sample_ms, position, position_ns;
    int64_t underruns, restarts, gaps, retired, overflow;
    int margin_ms;
    // Writer publishes a coherent sample under the short producer mutex.
    int64_t snapshot[AUDIO_STATS], snapshot_ms;
    int burst, replacement, fading;
    int64_t last_input_ms, recover_until_ms;
    int64_t report_ms;
    int longest_gap_ms, lost, concealed, skipped, edges, previous_frames;
#ifndef NDEBUG
    atomic_int test_filled, test_skipped, test_xruns, test_lead, test_burst;
#endif
    int64_t retry_ms;
    pthread_t thread;
    pthread_mutex_t lock;
    pthread_cond_t ready;
    int stopping, head, count, queued_port;
    int16_t queue[QUEUE_FRAMES*2];
#ifndef NDEBUG
    atomic_int test_port, test_frames, test_opens, simulate_stall;
#endif
};

JNIEXPORT void JNICALL
Java_com_example_parsecdemo_PortalPlayback_configure(JNIEnv *env, jclass cls, jint port, jint level)
{
    if (level < 0 || level > 64 || port < 0) return;
    // -63 to 0 dB in one-dB intervals. Zero is an explicit mute.
    int gain = level == 0 ? 0 : (int)lround(32768.0 * pow(10.0, (level - 64) / 20.0));
    atomic_store(&gain_q15, gain);
    atomic_store(&preferred_port, port);
}

static int64_t now_ms(void)
{
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000LL + t.tv_nsec / 1000000;
}

static void release_stream(struct aaudio *ctx)
{
    if (!ctx->stream) return;
    AAudioStream_requestStop(ctx->stream);
    AAudioStream_close(ctx->stream);
    ctx->stream = NULL;
    pthread_mutex_lock(&ctx->lock);
    ctx->snapshot_ms=0;
    pthread_mutex_unlock(&ctx->lock);
}

// The Portal's low latency MMAP endpoint can stop consuming data while
// still reporting STARTED. Use the regular Android mixer for media.
static int open_stream(struct aaudio *ctx, int port)
{
    AAudioStreamBuilder *b = NULL;
    if (AAudio_createStreamBuilder(&b) != AAUDIO_OK) return 0;
    AAudioStreamBuilder_setDeviceId(b, port);
    AAudioStreamBuilder_setSampleRate(b, 48000);
    AAudioStreamBuilder_setChannelCount(b, 2);
    AAudioStreamBuilder_setFormat(b, AAUDIO_FORMAT_PCM_I16);
    AAudioStreamBuilder_setPerformanceMode(b, AAUDIO_PERFORMANCE_MODE_NONE);
    AAudioStreamBuilder_setUsage(b, AAUDIO_USAGE_MEDIA);
    AAudioStreamBuilder_setContentType(b, AAUDIO_CONTENT_TYPE_MOVIE);
    aaudio_result_t rc = AAudioStreamBuilder_openStream(b, &ctx->stream);
    AAudioStreamBuilder_delete(b);
    if (rc != AAUDIO_OK) { ctx->stream = NULL; return 0; }
    int actual = AAudioStream_getDeviceId(ctx->stream);
    if ((port && actual && actual != port) || AAudioStream_requestStart(ctx->stream) != AAUDIO_OK) {
        release_stream(ctx);
        return 0;
    }
    ctx->timeouts = 0;
    ctx->xruns = AAudioStream_getXRunCount(ctx->stream);
    memset(&ctx->history,0,sizeof(ctx->history));
    ctx->observed_read = ctx->observed_ms = ctx->fill_after = 0;
    ctx->replacement = ctx->fading = 0;
    ctx->clock=(struct playback_clock){0};
    ctx->sample_ms=ctx->position_ns=0;
    ctx->margin_ms=4;
    ctx->burst = AAudioStream_getFramesPerBurst(ctx->stream);
    // Portal AAudio reports 962 including padding. AudioFlinger consumes
    // exactly 960. Don't mistake a full 20 ms block for a two-frame gap.
    if (ctx->burst == 962) ctx->burst = 960;
#ifndef NDEBUG
    atomic_store(&ctx->test_burst, ctx->burst);
#endif
#ifndef NDEBUG
    atomic_fetch_add(&ctx->test_opens,1);
#endif
    __android_log_print(ANDROID_LOG_INFO,TAG,"Opened mixer port=%d requested=%d",actual,port);
    return 1;
}

static int16_t scale(int16_t x, int gain)
{
    return (int16_t)(((int32_t)x * gain) / 32768);
}

// Blend the first two milliseconds after a discontinuity. Steady-state
// playback is untouched and no extra PCM is queued or time-stretched.
static void blend_start(int16_t *pcm, int frames, int left, int right)
{
    int n = frames < 96 ? frames : 96;
    for (int i = 0; i < n; i++) {
        int w = i + 1;
        pcm[2*i] = (int16_t)((left*(n-w) + pcm[2*i]*w)/n);
        pcm[2*i+1] = (int16_t)((right*(n-w) + pcm[2*i+1]*w)/n);
    }
}

static void output(struct aaudio *ctx, int16_t *pcm, int frames, int port, int dropped)
{
    if (port != ctx->requested) {
        release_stream(ctx);
        ctx->requested = port;
        ctx->retry_ms = 0;
    }
    if (!ctx->stream) {
        if (now_ms() < ctx->retry_ms) return;
        if (!open_stream(ctx,port)) {
            // Never fall through to speaker when headphones were requested.
            ctx->retry_ms = now_ms() + 750;
            __android_log_print(ANDROID_LOG_WARN,TAG,"Output %d unavailable, retrying",port);
            return;
        }
    }
    int gain = atomic_load(&gain_q15);
    if (gain != 32768)
        for (int i=0;i<frames*2;i++) pcm[i] = scale(pcm[i],gain);
    int32_t xruns = AAudioStream_getXRunCount(ctx->stream);
    if (xruns>ctx->xruns) {
        ctx->underruns+=xruns-ctx->xruns;
        ctx->clock=(struct playback_clock){0};
        ctx->position_ns=0;
        // React to missed mixer ticks without raising steady buffer size.
        ctx->margin_ms=6;
    }
    if (!gain || xruns > ctx->xruns) {
        memset(&ctx->history,0,sizeof(ctx->history));
        if (gain) blend_start(pcm,frames,0,0);
    } else if (ctx->fading || dropped) rejoin(&ctx->history,pcm,frames);
    ctx->fading = 0;
#ifndef NDEBUG
    atomic_store(&ctx->test_xruns,xruns);
#endif
    ctx->xruns = xruns;
    while (frames && port==atomic_load(&preferred_port)) {
        int written;
#ifndef NDEBUG
        if (atomic_load(&ctx->simulate_stall)>0) {
            atomic_fetch_sub(&ctx->simulate_stall,1);
            written=0;
        } else
#endif
        written=AAudioStream_write(ctx->stream,pcm,frames,40000000);
        if (written<=0) {
            ctx->fading=1;
            if ((written==0 || written==AAUDIO_ERROR_TIMEOUT) && ++ctx->timeouts<3) return;
            __android_log_print(ANDROID_LOG_WARN,TAG,"Restarting mixer after write result %d",written);
            ctx->restarts++;
            release_stream(ctx);
            ctx->retry_ms=now_ms()+80;
            return;
        }
        ctx->timeouts=0;
#ifndef NDEBUG
        atomic_store(&ctx->test_port,AAudioStream_getDeviceId(ctx->stream));
        atomic_store(&ctx->test_frames,(int)AAudioStream_getFramesRead(ctx->stream));
        atomic_store(&ctx->test_lead,(int)(AAudioStream_getFramesWritten(ctx->stream)
                         - AAudioStream_getFramesRead(ctx->stream)));
#endif
        remember(&ctx->history,pcm,written);
        frames -= written;
        pcm += written*2;
    }
}

// Only the mixer thread accesses the AAudio handle. The SDK producer never
// waits for a blocking write, stream restart, or device query.
static int ready_frames(struct aaudio *ctx)
{
    int64_t read = AAudioStream_getFramesRead(ctx->stream);
    int64_t now = now_ms();
    // A changed playback head means a mixer tick occurred sometime
    // after our previous observation. Normally wait until four ms before the
    // earliest next tick so real samples get priority over concealment.
    if (read != ctx->observed_read) {
        ctx->observed_read = read;
        ctx->fill_after = ctx->observed_ms + ctx->burst/48 - ctx->margin_ms;
    }
    ctx->observed_ms = now;
    int64_t written=AAudioStream_getFramesWritten(ctx->stream);
    int64_t n=written-read;
    if (now-ctx->sample_ms>=250) {
        ctx->sample_ms=now;
        int64_t position, time;
        if (AAudioStream_getTimestamp(ctx->stream,CLOCK_MONOTONIC,&position,&time)==AAUDIO_OK &&
                position>=0 && position<=written && time>ctx->position_ns &&
                time/1000000<=now+50 && time/1000000>=now-500) {
            ctx->position=position;
            ctx->position_ns=time;
            clock_sample(&ctx->clock,position,time);
        } else if (now-ctx->position_ns/1000000>1000) {
            ctx->position_ns=0;
            ctx->clock=(struct playback_clock){0};
        }
        pthread_mutex_lock(&ctx->lock);
        int64_t values[AUDIO_STATS]={written,read,ctx->count,ctx->underruns,ctx->restarts,
            ctx->gaps,ctx->retired,ctx->overflow,
            ctx->clock.windows>=3 ? lround(ctx->clock.ppm) : INT64_MIN,
            ctx->position_ns ? ctx->position : -1};
        memcpy(ctx->snapshot,values,sizeof(values));
        ctx->snapshot_ms=now;
        pthread_mutex_unlock(&ctx->lock);
    }
    return n >= 0 && n <= INT32_MAX ? (int)n : -1;
}

// The regular Portal mixer takes 960 frames per tick. If a short network
// gap would leave it with a partial tick, taper to zero instead of letting
// the waveform stop abruptly. Never prime, reopen or grow an output here.
static void cover_gap(struct aaudio *ctx, int16_t *pcm)
{
    int port = ctx->requested;
    if (port != atomic_load(&preferred_port) || !ctx->stream ||
        ctx->burst <= 0 || ctx->burst > CHUNK) return;

    int ready = ready_frames(ctx);
    if (ready < 0 || ready >= ctx->burst || now_ms() < ctx->fill_after) return;
    int need = ctx->burst - ready;
    if (atomic_load(&gain_q15)) bridge_gap(&ctx->history,pcm,need);
    else memset(pcm,0,need*2*sizeof(int16_t));

    // Recheck arrivals after reading the playback head. The write has
    // timeout zero and is never performed under the producer's mutex.
    pthread_mutex_lock(&ctx->lock);
    int empty = !ctx->count && !ctx->stopping;
    pthread_mutex_unlock(&ctx->lock);
    if (!empty || port != atomic_load(&preferred_port)) return;
    int n = AAudioStream_write(ctx->stream,pcm,need,0);
    if (n <= 0) return;
    if (!ctx->fading) ctx->gaps++;
    ctx->history.covered += n;
    ctx->fading = 1;
    if (now_ms() > ctx->recover_until_ms) ctx->replacement = 0;
    ctx->replacement += n;
    if (ctx->replacement > QUEUE_FRAMES) ctx->replacement = QUEUE_FRAMES;
    ctx->recover_until_ms = now_ms() + 200;
    ctx->concealed += n;
#ifndef NDEBUG
    atomic_fetch_add(&ctx->test_filled,n);
#endif
}

// Reclaim only late samples that arrive in a catch-up burst. A genuine
// source gap has no backlog, so its first valid packet is kept.
static void retire_late(struct aaudio *ctx, int ready, int64_t now)
{
    if (now > ctx->recover_until_ms) ctx->replacement = 0;
    if (ctx->replacement <= 0 || ready < 0) return;
    // Leave the normal three-period mixer capacity alone. Trim only
    // when late packets would otherwise wait behind a full mixer.
    int n=late_frames(ready,ctx->count,ctx->burst,ctx->replacement);
    if (!n) return;
    ctx->retired+=n;
    ctx->head = (ctx->head + n) % QUEUE_FRAMES;
    ctx->count -= n;
    ctx->replacement -= n;
    ctx->skipped += n;
    ctx->discontinuity = 1;
#ifndef NDEBUG
    atomic_fetch_add(&ctx->test_skipped,n);
#endif
}

static void *playback(void *opaque)
{
    struct aaudio *ctx=opaque;
    int16_t pcm[CHUNK*2];
    pthread_setname_np(pthread_self(),"PortalAudio");
    for (;;) {
        pthread_mutex_lock(&ctx->lock);
        while (!ctx->count && !ctx->stopping) {
            // Stop waking on pause, silence, or a disconnected client.
            int64_t age = now_ms() - ctx->last_input_ms;
            if (!ctx->stream || age >= 150 || ctx->requested != atomic_load(&preferred_port)) {
                pthread_cond_wait(&ctx->ready,&ctx->lock);
                continue;
            }
            // A slightly slow source can miss a mixer deadline even with
            // a packet every 10 ms. Check within that interval as well.
            int64_t wake = now_ms() + (age < 5 ? 5-age : 2);
            // Real packets signal ready immediately. A known mixer deadline
            // avoids redundant 2 ms wakeups while there is still enough PCM.
            if (ctx->fill_after>wake && ctx->fill_after-wake<=20) wake=ctx->fill_after;
            struct timespec ts = {wake/1000,(wake%1000)*1000000};
            if (pthread_cond_timedwait(&ctx->ready,&ctx->lock,&ts)==ETIMEDOUT &&
                    !ctx->count && !ctx->stopping) {
                pthread_mutex_unlock(&ctx->lock);
                cover_gap(ctx,pcm);
                pthread_mutex_lock(&ctx->lock);
            }
        }
        if (ctx->stopping) {
            pthread_mutex_unlock(&ctx->lock);
            break;
        }
        if (ctx->replacement && ctx->stream) {
            pthread_mutex_unlock(&ctx->lock);
            int ready = ready_frames(ctx);
            pthread_mutex_lock(&ctx->lock);
            if (ctx->requested == ctx->queued_port) retire_late(ctx,ready,now_ms());
            if (ctx->stopping || !ctx->count) {
                pthread_mutex_unlock(&ctx->lock);
                continue;
            }
        }
        int port=ctx->queued_port;
        int dropped=ctx->discontinuity;
        ctx->discontinuity=0;
        int n=ctx->count<CHUNK ? ctx->count : CHUNK;
        int first=QUEUE_FRAMES-ctx->head;
        if (first>n) first=n;
        memcpy(pcm,ctx->queue+ctx->head*2,first*2*sizeof(int16_t));
        memcpy(pcm+first*2,ctx->queue,(n-first)*2*sizeof(int16_t));
        ctx->head=(ctx->head+n)%QUEUE_FRAMES;
        ctx->count-=n;
        int64_t now = now_ms();
        int report = now-ctx->report_ms >= 5000;
        int gap = ctx->longest_gap_ms, lost = ctx->lost, edges = ctx->edges;
        if (report) {
            ctx->report_ms=now;
            if (ctx->margin_ms>4) ctx->margin_ms--;
            ctx->longest_gap_ms=ctx->lost=ctx->edges=0;
        }
        pthread_mutex_unlock(&ctx->lock);
        if (port==atomic_load(&preferred_port)) output(ctx,pcm,n,port,dropped);
        int ahead = ctx->stream ? ready_frames(ctx) : 0;
        if (report && ctx->stream) {
            __android_log_print(ANDROID_LOG_DEBUG,TAG,
                "maxGapMs=%d burst=%d ready=%d underruns=%d overflow=%d filled=%d retired=%d edges=%d",
                gap,ctx->burst,ahead,ctx->xruns,lost,ctx->concealed,ctx->skipped,edges);
            ctx->concealed=ctx->skipped=0;
        }
    }
    release_stream(ctx);
    memset(&ctx->history,0,sizeof(ctx->history));
    return NULL;
}

int aaudio_stats(struct aaudio *ctx,int64_t *out)
{
    if (!ctx) return 0;
    pthread_mutex_lock(&ctx->lock);
    int valid=ctx->snapshot_ms && now_ms()-ctx->snapshot_ms<1000 &&
              ctx->queued_port==atomic_load(&preferred_port);
    if (valid) memcpy(out,ctx->snapshot,sizeof(ctx->snapshot));
    pthread_mutex_unlock(&ctx->lock);
    return valid;
}

void aaudio_init(struct aaudio **ctx_out)
{
    struct aaudio *ctx=*ctx_out=calloc(1,sizeof(struct aaudio));
    if (!ctx) return;
    pthread_mutex_init(&ctx->lock,NULL);
    pthread_condattr_t attr;
    pthread_condattr_init(&attr);
    pthread_condattr_setclock(&attr,CLOCK_MONOTONIC);
    pthread_cond_init(&ctx->ready,&attr);
    pthread_condattr_destroy(&attr);
    ctx->report_ms=now_ms();
    if (pthread_create(&ctx->thread,NULL,playback,ctx)!=0) {
        pthread_cond_destroy(&ctx->ready);
        pthread_mutex_destroy(&ctx->lock);
        free(ctx);
        *ctx_out=NULL;
        __android_log_print(ANDROID_LOG_ERROR,TAG,"Could not create playback thread");
    }
}

void aaudio_destroy(struct aaudio **ctx_out)
{
    if (!ctx_out || !*ctx_out) return;
    struct aaudio *ctx=*ctx_out;
    pthread_mutex_lock(&ctx->lock);
    ctx->stopping=1;
    pthread_cond_signal(&ctx->ready);
    pthread_mutex_unlock(&ctx->lock);
    pthread_join(ctx->thread,NULL);
    free(ctx->delay);
    pthread_cond_destroy(&ctx->ready);
    pthread_mutex_destroy(&ctx->lock);
    free(ctx);
    *ctx_out=NULL;
}

static void enqueue(int16_t *pcm, uint32_t frames, struct aaudio *ctx, int port)
{
    if (!ctx || !pcm || !frames) return;
    if (frames>QUEUE_FRAMES) {
        pcm+=(size_t)(frames-QUEUE_FRAMES)*2;
        frames=QUEUE_FRAMES;
    }
    pthread_mutex_lock(&ctx->lock);
    int64_t now = now_ms();
    int64_t gap = now - ctx->last_input_ms;
    if (ctx->last_input_ms && gap>ctx->longest_gap_ms && gap<INT32_MAX)
        ctx->longest_gap_ms=(int)gap;
    ctx->last_input_ms=now;
    if (port!=ctx->queued_port) {
        ctx->queued_port=port;
        ctx->previous_frames=0;
        ctx->count=0;
        ctx->discontinuity=0;
    }
    int tail=(ctx->head+ctx->count)%QUEUE_FRAMES;
    int first=QUEUE_FRAMES-tail;
    if (first>(int)frames) first=(int)frames;
    memcpy(ctx->queue+tail*2,pcm,first*2*sizeof(int16_t));
    memcpy(ctx->queue,pcm+first*2,(frames-first)*2*sizeof(int16_t));
    if (ctx->previous_frames>=9 && frames>=48 && frames<=QUEUE_FRAMES-9 && gap<100)
        ctx->edges+=smooth_packet_edge(ctx->queue,QUEUE_FRAMES,tail);
    ctx->previous_frames=(int)frames;
    ctx->count+=(int)frames;
    if (ctx->count>QUEUE_FRAMES) {
        ctx->overflow+=ctx->count-QUEUE_FRAMES;
        ctx->lost += ctx->count-QUEUE_FRAMES;
        ctx->discontinuity=1;
        ctx->head=(tail+frames)%QUEUE_FRAMES;
        ctx->count=QUEUE_FRAMES;
    }
    pthread_cond_signal(&ctx->ready);
    pthread_mutex_unlock(&ctx->lock);
}

void aaudio_set_delay(struct aaudio *ctx, int millis)
{
    if (ctx && millis>=0 && millis<=1000) atomic_store(&ctx->delay_ms,millis);
}

static void push_delayed(struct delay_queue *q, const int16_t *pcm, uint32_t frames, int64_t now)
{
    while (frames) {
        if (q->count==DELAY_SLOTS) {
            q->head=(q->head+1)%DELAY_SLOTS;
            q->count--;
        }
        struct delayed_block *b=&q->blocks[(q->head+q->count++)%DELAY_SLOTS];
        b->received=now;
        b->frames=frames>SLOT_FRAMES?SLOT_FRAMES:(int)frames;
        memcpy(b->pcm,pcm,b->frames*2*sizeof(int16_t));
        pcm+=2*b->frames;
        frames-=b->frames;
    }
}

static struct delayed_block *pop_due(struct delay_queue *q, int64_t now, int ms, int port)
{
    // Never redirect old audio to another output or replay it on resume.
    if (port!=q->port || now-q->last_tick>100 || !ms) {
        q->count=q->head=0;
        q->port=port;
    }
    q->last_tick=now;
    while (q->count) {
        struct delayed_block *b=&q->blocks[q->head];
        int64_t late=now-b->received-ms;
        if (late<0) break;
        q->head=(q->head+1)%DELAY_SLOTS;
        q->count--;
        // Reducing the offset drops obsolete samples instead of speeding up.
        if (late<60) return b;
    }
    return NULL;
}

void aaudio_tick(struct aaudio *ctx)
{
    int ms=atomic_load(&ctx->delay_ms);
    if (!ms) {
        if (ctx->delay) { free(ctx->delay); ctx->delay=NULL; }
        return;
    }
    if (!ctx->delay) ctx->delay=calloc(1,sizeof(struct delay_queue));
    if (!ctx->delay) return;
    int port=atomic_load(&preferred_port);
    int64_t now=now_ms();
    struct delayed_block *b;
    while ((b=pop_due(ctx->delay,now,ms,port))) enqueue(b->pcm,b->frames,ctx,port);
}

void aaudio_play(int16_t *pcm, uint32_t frames, void *opaque)
{
    struct aaudio *ctx=opaque;
    if (!ctx || !pcm || !frames) return;
    int port=atomic_load(&preferred_port);
    if (!ctx->delay) {
        enqueue(pcm,frames,ctx,port);
        return;
    }
    if (ctx->delay->port==port) push_delayed(ctx->delay,pcm,frames,now_ms());
}

#ifndef NDEBUG
JNIEXPORT jboolean JNICALL
Java_com_example_parsecdemo_PortalPlayback_delayProbe(JNIEnv *env, jclass cls)
{
    struct delay_queue *q=calloc(1,sizeof(*q));
    if (!q) return JNI_FALSE;
    int16_t data[960]={0};
    int ok=1;
    for (int t=0;t<10000;t+=10) {
        struct delayed_block *b=pop_due(q,t,500,7);
        if (t<500 ? b!=NULL : (!b || b->pcm[0]!=t-500 || b->frames!=480)) ok=0;
        data[0]=t;
        push_delayed(q,data,480,t);
    }
    if (pop_due(q,10000,500,8) || q->count) ok=0;
    for (int i=0;i<300;i++) push_delayed(q,data,480,10000);
    if (q->count!=DELAY_SLOTS || pop_due(q,10200,200,8) || q->count) ok=0;
    push_delayed(q,data,480,10200);
    if (pop_due(q,10295,25,8) || q->count) ok=0;
    free(q);
    return ok?JNI_TRUE:JNI_FALSE;
}
#endif

#ifndef NDEBUG
// In-memory continuity check. No samples here reach Android.
static int check_continuity(void)
{
    struct continuity h={0};
    int16_t wave[HISTORY*2], patch[960*2];
    for (int i=0;i<HISTORY;i++) {
        wave[2*i]=(int16_t)(12000-250*abs((i%192)-96));
        wave[2*i+1]=-wave[2*i];
    }
    // A continuous ramp stays unchanged. Check a discontinuity that
    // spans the ring wrap, and preserve the clean right channel.
    if (smooth_packet_edge(wave,HISTORY,192)) return 0;
    int16_t edge[128*2]={0};
    for (int i=0;i<60;i++) edge[2*((120+i)%128)]=30000;
    if (!smooth_packet_edge(edge,128,120) || edge[240]>100 || edge[78]!=30000) return 0;
    for (int i=0;i<48;i++) {
        int k=(120+i)%128;
        if (edge[2*k+1] || abs(edge[2*k]-edge[2*((k+127)%128)])>1000) return 0;
    }
    remember(&h,wave,HISTORY);
    bridge_gap(&h,patch,960);
    if (h.period!=192 || patch[1918] || patch[1919]) return 0;
    for (int i=0;i<960;i++) {
        if (patch[i*2]!=-patch[i*2+1]) return 0;
        if (i>=12 && i<240 && patch[2*i]!=wave[2*i]) return 0;
        if (i>0 && abs(patch[i*2]-patch[i*2-2])>550) return 0;
    }
    h.covered=960;
    bridge_gap(&h,patch,960);
    for (int i=0;i<1920;i++) if (patch[i]) return 0;
    h.covered=48;
    memcpy(patch,wave,OVERLAP*2*sizeof(int16_t));
    rejoin(&h,patch,OVERLAP);
    return abs(patch[0]-wave[96])<256 && patch[190]==wave[190];
}

// Feed only zeros to the physical jack. Compare playback lead at the same
// packet cadence before and after a missing block and a delayed burst.
JNIEXPORT jintArray JNICALL
Java_com_example_parsecdemo_PortalPlayback_gapProbe(JNIEnv *env, jclass cls)
{
    struct aaudio *ctx;
    aaudio_init(&ctx);
    if (!ctx) return NULL;
    int16_t zeros[960] = {0};
    int64_t start = now_ms();
    int steady=0, after=0, initial=0, initial_xruns=0;
    for (int i=0;i<400;i++) {
        int64_t wait = start + 10*i - now_ms();
        if (wait>0) usleep(wait*1000);
        if (i==98) {
            initial=atomic_load(&ctx->test_filled);
            initial_xruns=atomic_load(&ctx->test_xruns);
        }
        if ((i>=100 && i<109) || (i>=230 && i<239)) continue;
        if (i==239)
            for (int extra=0;extra<9;extra++) aaudio_play(zeros,480,ctx);
        aaudio_play(zeros,480,ctx);
        if (i>=40 && i<90) steady+=atomic_load(&ctx->test_lead);
        if (i>=340 && i<390) after+=atomic_load(&ctx->test_lead);
    }
    jint info[] = {atomic_load(&ctx->test_burst),initial,
        atomic_load(&ctx->test_filled)-initial,atomic_load(&ctx->test_skipped),
        atomic_load(&ctx->test_xruns)-initial_xruns,steady/50,after/50,
        atomic_load(&ctx->test_frames),check_continuity()};
    int64_t values[AUDIO_STATS];
    if (!aaudio_stats(ctx,values) || values[0]<values[1] || values[1]<=0 ||
        values[2]<0 || values[2]>QUEUE_FRAMES || values[5]==0) info[8]=0;
    aaudio_destroy(&ctx);
    jintArray result=(*env)->NewIntArray(env,9);
    (*env)->SetIntArrayRegion(env,result,0,9,info);
    return result;
}

JNIEXPORT jintArray JNICALL
Java_com_example_parsecdemo_PortalPlayback_silentProbe(JNIEnv *env, jclass cls, jboolean recovery)
{
    struct aaudio *ctx;
    aaudio_init(&ctx);
    int16_t zeros[960] = {0};
    int port=atomic_load(&preferred_port);
    int initial_xruns=0;
    for (int i=0;ctx && i<(recovery?1250:75);i++) {
        if (recovery && i==400) initial_xruns=atomic_load(&ctx->test_xruns);
        if (recovery && i==100) atomic_store(&ctx->simulate_stall,3);
        if (recovery && i==200) atomic_store(&preferred_port,0);
        if (recovery && i==300) atomic_store(&preferred_port,port);
        aaudio_play(zeros,480,ctx);
        // Slow the producer deliberately after recovery to emulate drift.
        usleep(recovery && i>=400 ? 10200 : 10000);
    }
    int16_t edge[] = {30000,-30000,30000,-30000,30000,-30000,30000,-30000};
    blend_start(edge,4,0,0);
    jint info[] = { ctx ? atomic_load(&ctx->test_port) : -1,
        ctx ? atomic_load(&ctx->test_frames) : -1,
        scale(30000,atomic_load(&gain_q15)), ctx ? atomic_load(&ctx->test_opens) : 0,
        edge[0],edge[1],edge[6],edge[7],
        ctx ? atomic_load(&ctx->test_xruns)-initial_xruns : -1 };
    aaudio_destroy(&ctx);
    jintArray result = (*env)->NewIntArray(env,9);
    (*env)->SetIntArrayRegion(env,result,0,9,info);
    return result;
}
#endif
