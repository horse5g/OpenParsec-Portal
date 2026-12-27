#include "aaudio.h"

#include <aaudio/AAudio.h>
#include <android/log.h>
#include <jni.h>
#include <math.h>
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

struct aaudio {
    AAudioStream *stream;
    int32_t requested, timeouts;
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

static void output(struct aaudio *ctx, int16_t *pcm, int frames, int port)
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
            if ((written==0 || written==AAUDIO_ERROR_TIMEOUT) && ++ctx->timeouts<3) return;
            __android_log_print(ANDROID_LOG_WARN,TAG,"Restarting mixer after write result %d",written);
            release_stream(ctx);
            ctx->retry_ms=now_ms()+80;
            return;
        }
        ctx->timeouts=0;
#ifndef NDEBUG
        atomic_store(&ctx->test_port,AAudioStream_getDeviceId(ctx->stream));
        atomic_store(&ctx->test_frames,(int)AAudioStream_getFramesRead(ctx->stream));
#endif
        frames -= written;
        pcm += written*2;
    }
}

// The renderer holds parsecLock during the SDK callback. It should never
// wait for Android to start, drain or close an audio output.
static void *playback(void *opaque)
{
    struct aaudio *ctx=opaque;
    int16_t pcm[CHUNK*2];
    pthread_setname_np(pthread_self(),"PortalAudio");
    for (;;) {
        pthread_mutex_lock(&ctx->lock);
        while (!ctx->count && !ctx->stopping) pthread_cond_wait(&ctx->ready,&ctx->lock);
        if (ctx->stopping) {
            pthread_mutex_unlock(&ctx->lock);
            break;
        }
        int port=ctx->queued_port;
        int n=ctx->count<CHUNK ? ctx->count : CHUNK;
        if (n>QUEUE_FRAMES-ctx->head) n=QUEUE_FRAMES-ctx->head;
        memcpy(pcm,ctx->queue+ctx->head*2,n*2*sizeof(int16_t));
        ctx->head=(ctx->head+n)%QUEUE_FRAMES;
        ctx->count-=n;
        pthread_mutex_unlock(&ctx->lock);
        if (port==atomic_load(&preferred_port)) output(ctx,pcm,n,port);
    }
    release_stream(ctx);
    return NULL;
}

void aaudio_init(struct aaudio **ctx_out)
{
    struct aaudio *ctx=*ctx_out=calloc(1,sizeof(struct aaudio));
    if (!ctx) return;
    pthread_mutex_init(&ctx->lock,NULL);
    pthread_cond_init(&ctx->ready,NULL);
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
    pthread_cond_destroy(&ctx->ready);
    pthread_mutex_destroy(&ctx->lock);
    free(ctx);
    *ctx_out=NULL;
}

void aaudio_play(int16_t *pcm, uint32_t frames, void *opaque)
{
    struct aaudio *ctx=opaque;
    if (!ctx || !pcm || !frames) return;
    if (frames>QUEUE_FRAMES) {
        pcm+=(size_t)(frames-QUEUE_FRAMES)*2;
        frames=QUEUE_FRAMES;
    }
    pthread_mutex_lock(&ctx->lock);
    int port=atomic_load(&preferred_port);
    if (port!=ctx->queued_port) {
        ctx->queued_port=port;
        ctx->count=0;
    }
    int tail=(ctx->head+ctx->count)%QUEUE_FRAMES;
    int first=QUEUE_FRAMES-tail;
    if (first>(int)frames) first=(int)frames;
    memcpy(ctx->queue+tail*2,pcm,first*2*sizeof(int16_t));
    memcpy(ctx->queue,pcm+first*2,(frames-first)*2*sizeof(int16_t));
    ctx->count+=(int)frames;
    if (ctx->count>QUEUE_FRAMES) {
        ctx->head=(tail+frames)%QUEUE_FRAMES;
        ctx->count=QUEUE_FRAMES;
    }
    pthread_cond_signal(&ctx->ready);
    pthread_mutex_unlock(&ctx->lock);
}

#ifndef NDEBUG
JNIEXPORT jintArray JNICALL
Java_com_example_parsecdemo_PortalPlayback_silentProbe(JNIEnv *env, jclass cls, jboolean recovery)
{
    struct aaudio *ctx;
    aaudio_init(&ctx);
    int16_t zeros[960] = {0};
    int port=atomic_load(&preferred_port);
    for (int i=0;ctx && i<(recovery?1250:75);i++) {
        if (recovery && i==100) atomic_store(&ctx->simulate_stall,3);
        if (recovery && i==200) atomic_store(&preferred_port,0);
        if (recovery && i==300) atomic_store(&preferred_port,port);
        aaudio_play(zeros,480,ctx);
        usleep(10000);
    }
    jint info[] = { ctx ? atomic_load(&ctx->test_port) : -1,
        ctx ? atomic_load(&ctx->test_frames) : -1,
        scale(30000,atomic_load(&gain_q15)), ctx ? atomic_load(&ctx->test_opens) : 0 };
    aaudio_destroy(&ctx);
    jintArray result = (*env)->NewIntArray(env,4);
    (*env)->SetIntArrayRegion(env,result,0,4,info);
    return result;
}
#endif
