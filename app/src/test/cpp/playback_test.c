// Portable replay of production clock and PCM helpers, no mixer or SDK.
#include <assert.h>
#include <stdio.h>
#include "../../main/cpp/playback_clock.h"
#include "../../main/cpp/continuity.h"

int main(void)
{
    for (int rate=-200;rate<=200;rate+=25) {
        struct playback_clock clock={0};
        for (int tick=0;tick<=14400;tick++) {
            int64_t time=1000000000LL+250000000LL*tick;
            int64_t frames=llround(12000.0*tick*(1.0+rate/1e6));
            clock_sample(&clock,frames,time);
            if (tick>=120) assert(fabs(clock.ppm-rate)<2.1);
        }
        assert(clock.windows==360);
        clock_sample(&clock,0,3602000000000LL);
        assert(!clock.windows);
    }
    assert(late_frames(1920,960,960,480)==0);
    assert(late_frames(2400,1440,960,480)==480);
    assert(late_frames(2400,720,960,960)==240);
    assert(late_frames(-1,2880,960,2880)==0);
    struct continuity h={0};
    int16_t pcm[2*HISTORY],gap[1920];
    for (int i=0;i<HISTORY;i++) {
        pcm[i*2]=(int16_t)(12000-250*abs(i%192-96));
        pcm[i*2+1]=-pcm[i*2];
    }
    remember(&h,pcm,HISTORY);
    bridge_gap(&h,gap,960);
    assert(h.period==192 && gap[1918]==0);
    for (int i=1;i<960;i++) {
        assert(gap[i*2]==-gap[i*2+1]);
        assert(abs(gap[i*2]-gap[i*2-2])<550);
    }
    h.covered=960;
    bridge_gap(&h,gap,960);
    for (int i=0;i<1920;i++) assert(!gap[i]);
    rejoin(&h,pcm,OVERLAP);
    assert(abs(pcm[0])<=125);
    assert(!smooth_packet_edge(pcm,HISTORY,192));
    puts("17 one-hour clock replays, route reset, burst limits and gap continuity passed");
    return 0;
}
