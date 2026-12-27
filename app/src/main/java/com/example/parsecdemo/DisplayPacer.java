package com.example.parsecdemo;

/** GL-thread state. Time units are nanoseconds. A late wake-up costs more
 * than a slightly early frame, so back off quickly and recover slowly. */
final class DisplayPacer {
    private long period = 16_666_667;
    private long cost = 3_000_000;
    private long reserve;
    private long previous;
    private int sinceProbe;
    private boolean behind;

    void refresh(float hz) {
        if (hz >= 30 && hz <= 240) period = Math.round(1e9 / hz);
    }

    long offset(boolean paced) {
        if (!paced) return 0;
        return Math.max(0, Math.min(period/2, period*3/4-cost-reserve));
    }

    void begin(long frame, long now) {
        behind = (previous!=0 && frame-previous > period*3/2) || now-frame >= period;
        previous=frame;
        sinceProbe++;
    }

    // The native API cannot peek. A zero-timeout draw returns false and
    // preserves the last image if the decoder queue is already empty.
    boolean takeAnother(int calls, boolean fresh, long elapsed) {
        if (!fresh) {
            sinceProbe=0;
            return false;
        }
        if (calls>=3 || elapsed>=Math.min(period/4,4_000_000)) return false;
        if (calls==1 && !behind && sinceProbe<8) return false;
        sinceProbe=0;
        return true;
    }

    void finish(long frame, long start, long finish, boolean presented) {
        if (presented) {
            long sample=Math.min(period,Math.max(0,finish-start));
            cost += (sample-cost)/(sample>cost ? 3 : 24);
        }
        if (finish-frame > period-1_000_000 || behind)
            reserve = Math.min(period/2,reserve+2_000_000);
        else
            reserve = Math.max(0,reserve-100_000);
    }
}
