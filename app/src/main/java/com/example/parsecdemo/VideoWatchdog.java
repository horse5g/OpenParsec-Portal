package com.example.parsecdemo;

/** Foreground-only checks. A healthy redraw proves that the SDK is
 * responding, but does not prove that a new video frame was decoded. */
final class VideoWatchdog {
    private static final long STALL_MS = 15_000;
    private static final long EVIDENCE_WINDOW_MS = 7500;
    private long lastProgress, lastFresh, lastResponseMs, lastFrameMs;
    private long lastEncoderChangeMs;
    private float previousEncodeMs;
    private int encoderChanges;

    void reset(long progress, long fresh, long nowMs) {
        lastProgress = progress;
        lastResponseMs = nowMs;
        lastFresh = fresh;
        lastFrameMs = nowMs;
        lastEncoderChangeMs = nowMs;
        previousEncodeMs = 0;
        encoderChanges = 0;
    }

    boolean stalled(long progress, long fresh, float encodeMs, long nowMs) {
        if (fresh != lastFresh) reset(progress, fresh, nowMs);
        if (progress != lastProgress) {
            lastProgress = progress;
            lastResponseMs = nowMs;
        }
        if (nowMs - lastResponseMs >= STALL_MS) return true;

        // No SDK frame timestamps are available. Require repeated, recent
        // changes in host encode time before treating only redraws as a stall.
        // Network jitter, audio playback and a static desktop are insufficient.
        if (encodeMs > 0 && Float.isFinite(encodeMs)) {
            if (previousEncodeMs > 0 && previousEncodeMs != encodeMs) {
                if (nowMs - lastEncoderChangeMs > EVIDENCE_WINDOW_MS) encoderChanges = 0;
                encoderChanges++;
                lastEncoderChangeMs = nowMs;
            }
            previousEncodeMs = encodeMs;
        }
        return nowMs - lastFrameMs >= STALL_MS && encoderChanges >= 2
                && nowMs - lastEncoderChangeMs <= EVIDENCE_WINDOW_MS;
    }
}
