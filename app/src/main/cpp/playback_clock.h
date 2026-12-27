#pragma once
#include <stdint.h>
#include <math.h>

// Only mixer timestamp pairs are compared. This estimates the output
// device's rate relative to CLOCK_MONOTONIC, never the remote source clock.
struct playback_clock {
    int64_t frame, time;
    int windows;
    double ppm;
};

static void clock_sample(struct playback_clock *clock, int64_t frame, int64_t time)
{
    if (time<=0 || frame<0) return;
    if (clock->time && time==clock->time && frame==clock->frame) return;
    int64_t elapsed=time-clock->time;
    if (!clock->time || elapsed<=0 || elapsed>15000000000LL || frame<clock->frame) {
        *clock=(struct playback_clock){.frame=frame,.time=time};
        return;
    }
    if (elapsed<10000000000LL) return;
    double ppm=((frame-clock->frame)*1e9/(elapsed*48000.0)-1)*1e6;
    clock->frame=frame;
    clock->time=time;
    if (fabs(ppm)>1000) {
        clock->windows=0;
    } else {
        clock->ppm=clock->windows ? 0.75*clock->ppm+0.25*ppm : ppm;
        clock->windows++;
    }
}

// Never reclaim more than was concealed, or touch the normal mixer lead.
static int late_frames(int ready,int queued,int burst,int replacement)
{
    if (ready<0 || burst<=0 || replacement<=0) return 0;
    int64_t excess=(int64_t)ready+queued-3LL*burst;
    if (excess<=0) return 0;
    if (excess>replacement) excess=replacement;
    return excess>queued ? queued : (int)excess;
}
