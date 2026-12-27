package com.example.parsecdemo;

/** Recover from missed 60 Hz Portal refreshes without filling the swap queue.
 *  All calls except peakGapMs() belong to the GL thread. */
final class VideoPacer {
    private static final long PERIOD = 16_666_667L;
    private static final long DRAW_BUDGET = 4_000_000L;
    private long previous;
    private int debt;
    private final java.util.concurrent.atomic.AtomicLong peak = new java.util.concurrent.atomic.AtomicLong();

    void reset() {
        previous = 0;
        debt = 0;
        peak.set(0);
    }

    void begin(long now, boolean enabled) {
        long gap = previous == 0 ? 0 : now - previous;
        previous = now;
        peak.accumulateAndGet(gap, Math::max);
        if (!enabled) debt = 0;
        else if (gap >= PERIOD * 3 / 2)
            debt = (int) Math.min(6, debt + (gap + PERIOD / 2) / PERIOD - 1);
    }

    // The SDK redraws its last frame when empty. Stop probing immediately
    // on that result and count at most one fresh presentation per swap.
    boolean another(boolean fresh, int draws, long elapsed) {
        if (!fresh) debt = 0;
        if (debt == 0 || draws >= 3 || elapsed >= DRAW_BUDGET) return false;
        --debt;
        return true;
    }

    long peakGapMs() { return (peak.getAndSet(0) + 500_000) / 1_000_000; }
}
