package com.example.parsecdemo;

import java.util.concurrent.atomic.AtomicLong;

/** Bounded zero-timeout drain shared by GL and EGL. Only the render thread
 * mutates scheduling state. The SDK returns no timestamps or queue depth. */
final class VideoPacer {
    private static final long CHECK_INTERVAL = 125_000_000L;
    private long previous, nextCheck, budget;
    private boolean check, draining, enabled, deferred;
    private int cadence;
    private int quietTicks, cleanChecks, limit, sparseGaps;
    private long interval, retry;

    // Request a single check after an overlay closes, even if swaps continued.
    private volatile boolean resume;
    void recover() { resume=true; }
    private final AtomicLong peak = new AtomicLong();

    void reset() {
        previous = nextCheck = 0;
        check = draining = false;
        cadence=quietTicks=cleanChecks=sparseGaps=0;
        deferred=false;
        resume=false;
        peak.set(0);
    }

    void begin(long now, boolean enabled) {
        begin(now,enabled,16_666_667L,false);
    }

    void begin(long now, boolean enabled, long period, boolean late) {
        long gap = previous == 0 ? 0 : now - previous;
        previous = now;
        peak.accumulateAndGet(gap, Math::max);
        this.enabled=enabled;
        deferred=false;
        if (!enabled) {
            check = draining = false;
            cadence=quietTicks=cleanChecks=sparseGaps=0;
            nextCheck = 0;
            return;
        }
        if (nextCheck == 0) nextCheck = now + CHECK_INTERVAL;
        boolean missed = late || gap >= period * 3 / 2 || resume;
        resume=false;
        // Two empty ticks are unusual for near-refresh gameplay, but normal
        // for 24 fps video. Probe on the first fresh return, never while idle.
        boolean returning=(quietTicks>=5 && sparseGaps<2)
                || (quietTicks>=2 && Integer.bitCount(cadence)>=27);
        check = draining || missed || returning || now>=nextCheck;
        // A sparse stream drains naturally between fresh frames. Only
        // back off after clean probes, and cancel immediately on a burst.
        interval=cleanChecks<4 ? CHECK_INTERVAL :
                Integer.bitCount(cadence)<22 ? 500_000_000L : 200_000_000L;
        if (Integer.bitCount(cadence)>=22 && nextCheck>now+200_000_000L)
            nextCheck=now+CHECK_INTERVAL;
        limit=draining ? 4 : 3;
        retry=now+period*2;
        budget=Math.min(7_000_000L,(missed || draining || returning) ? period*2/5 : period/3);
        if (missed) nextCheck=now;
    }

    // A first-call miss between 24/30 fps frames should not restart the
    // probe timer. Only an actual second read completes a periodic check.
    boolean another(boolean fresh, int draws, long elapsed) {
        return another(fresh,draws,elapsed,Long.MAX_VALUE);
    }

    boolean another(boolean fresh,int draws,long elapsed,long remaining) {
        if (!enabled) return false;
        if (draws==1) {
            cadence=(cadence<<1) | (fresh?1:0);
            // A desktop producing isolated updates should not trigger an
            // extra SDK draw on every update. Motion clears this immediately.
            if (fresh) sparseGaps=quietTicks>=5 ? Math.min(2,sparseGaps+1) : 0;
            quietTicks=fresh ? 0 : Math.min(quietTicks+1,5);
        }
        if (draws>1) {
            cleanChecks=fresh ? 0 : Math.min(cleanChecks+1,4);
            nextCheck=previous+interval;
            draining=fresh;
        }
        if (!fresh) {
            if (draining && draws==1) nextCheck=retry;
            draining=false;
            return false;
        }
        // Reserve the observed mean cost of another SDK call as well as
        // the swap margin. A zero-timeout render can still take milliseconds.
        long estimate=Math.max(250_000L,elapsed/draws);
        boolean affordable=check && draws<limit && elapsed+estimate<=budget;
        deferred=affordable && estimate>=remaining;
        if (deferred) nextCheck=previous;
        return affordable && !deferred;
    }

    boolean needsTime() { return draining || deferred; }
    boolean atLimit(int calls) { return enabled && calls==limit; }

    long peakGapMs() { return (peak.getAndSet(0) + 500_000) / 1_000_000; }
}
