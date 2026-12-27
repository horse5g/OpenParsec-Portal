package com.example.parsecdemo;

import org.junit.Test;
import static org.junit.Assert.*;

public class VideoWatchdogTest {
    @Test public void reconnectRearmsDetectionForTheNextStall() {
        VideoWatchdog watchdog = new VideoWatchdog();
        watchdog.reset(100, 20, 0);
        assertFalse(watchdog.stalled(100, 20, 4f, 14_999));
        assertTrue(watchdog.stalled(100, 20, 4f, 15_000));
        watchdog.reset(0, 0, 17_000);
        assertFalse(watchdog.stalled(0, 0, 4f, 17_001));
        assertFalse(watchdog.stalled(1, 0, 4f, 20_000));
        assertTrue(watchdog.stalled(1, 0, 4f, 35_000));
    }

    @Test public void repeatedFramesAndTimeOffScreenDoNotTriggerRecovery() {
        VideoWatchdog watchdog = new VideoWatchdog();
        watchdog.reset(0, 0, 0);
        for (int tick = 1; tick <= 20; tick++) {
            assertFalse(watchdog.stalled(tick, 0, 4f, tick * 2500L));
        }
        watchdog.reset(20, 0, 90_000);
        assertFalse(watchdog.stalled(20, 0, 4f, 95_000));
    }

    @Test public void activeEncoderAndOnlyRedrawsTriggerRecovery() {
        VideoWatchdog watchdog = new VideoWatchdog();
        watchdog.reset(0, 0, 0);
        assertFalse(watchdog.stalled(10, 1, 4, 1000));
        assertFalse(watchdog.stalled(20, 1, 5, 8000));
        assertFalse(watchdog.stalled(30, 1, 6, 14000));
        assertTrue(watchdog.stalled(40, 1, 5, 16000));
        assertFalse(watchdog.stalled(50, 2, 6, 17000));
        assertFalse(watchdog.stalled(60, 2, 6, 35000));
    }

    @Test public void staleOrMissingEncoderSamplesDoNotCountAsMotion() {
        VideoWatchdog watchdog = new VideoWatchdog();
        watchdog.reset(0, 3, 0);
        assertFalse(watchdog.stalled(1, 3, 2, 1000));
        assertFalse(watchdog.stalled(2, 3, 3, 3000));
        assertFalse(watchdog.stalled(3, 3, 4, 5000));
        assertFalse(watchdog.stalled(4, 3, 0, 15000));
        assertFalse(watchdog.stalled(5, 3, Float.NaN, 20000));
        assertFalse(watchdog.stalled(6, 3, 5, 23000));
    }
}
