package com.example.parsecdemo;

import org.junit.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class StreamPacingTest {
    @Test public void adaptiveTimingAndBoundedDrain() {
        DisplayPacer p=new DisplayPacer();
        long initial=p.offset(true);
        assertTrue(initial>0);
        assertEquals(0,p.offset(false));
        p.begin(1,1);
        p.finish(1,1,18_000_000,true);
        assertTrue(p.offset(true)<initial);
        p.begin(40_000_000,41_000_000);
        assertTrue(p.takeAnother(1,true,100_000));
        assertTrue(p.takeAnother(2,true,300_000));
        assertFalse(p.takeAnother(3,true,400_000));
        assertFalse(p.takeAnother(1,true,5_000_000));
        assertFalse(p.takeAnother(1,false,50_000));
        for(int k=0;k<200;k++) {
            long f=60_000_000L+k*16_666_667L;
            p.begin(f,f);
            p.finish(f,f,f+1_000_000,true);
        }
        assertEquals(initial,p.offset(true));
        p.refresh(120);
        assertTrue(p.offset(true)<=4_166_667);
    }

    @Test public void steadyAndLegacyFramesNeverDoubleDraw() {
        VideoPacer p = new VideoPacer();
        long start = 1_000_000_000L;
        for (int i=0;i<60;i++) {
            p.begin(start + i * 16_666_667L, true);
            assertFalse(p.another(true, 1, 500_000));
        }
        assertEquals(17,p.peakGapMs());
        assertEquals(0,p.peakGapMs());
        p.begin(start + 1_200_000_000L,false);
        assertFalse(p.another(true, 1, 500_000));
    }

    @Test public void oneMissThenStop() {
        VideoPacer p = new VideoPacer();
        p.begin(1,true);
        p.begin(33_333_334,true);
        assertTrue(p.another(true,1,200_000));
        assertFalse(p.another(true,2,400_000));
    }

    @Test public void stallIsBoundedAndEmptyQueueCancelsDebt() {
        VideoPacer p = new VideoPacer();
        p.begin(1,true);
        p.begin(181_000_001,true);
        assertTrue(p.another(true,1,200_000));
        assertTrue(p.another(true,2,400_000));
        assertFalse(p.another(true,3,600_000));
        p.begin(198_000_001,true);
        assertFalse(p.another(true,1,4_000_000));
        assertFalse(p.another(false,1,300_000));
        p.begin(215_000_001,true);
        assertFalse(p.another(true,1,300_000));
        assertEquals(181,p.peakGapMs());
        p.reset();
        assertEquals(0,p.peakGapMs());
    }

    @Test public void pollWhileDrawStalledThenDetachAndRestart() throws Exception {
        StreamAudioPump pump = new StreamAudioPump();
        CountDownLatch polls = new CountDownLatch(8);
        AtomicInteger calls = new AtomicInteger();
        try {
            pump.start(() -> { calls.incrementAndGet(); polls.countDown(); });
            assertTrue(polls.await(1,TimeUnit.SECONDS));
            pump.stop();
            int old = calls.get();
            CountDownLatch newPoll = new CountDownLatch(3);
            pump.start(newPoll::countDown);
            assertTrue(newPoll.await(1,TimeUnit.SECONDS));
            assertEquals(old,calls.get());
        } finally { pump.stop(); }
    }
}
