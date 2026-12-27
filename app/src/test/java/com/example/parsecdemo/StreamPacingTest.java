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
        assertTrue(p.isLate());
        VideoPacer queue=new VideoPacer();
        queue.begin(41_000_000,true,p.periodNs(),p.isLate());
        assertTrue(queue.another(true,1,100_000));
        assertTrue(queue.another(true,2,300_000));
        assertFalse(queue.another(true,3,400_000));
        assertFalse(queue.another(true,1,8_000_000));
        assertFalse(queue.another(false,1,50_000));
        for(int k=0;k<200;k++) {
            long f=60_000_000L+k*16_666_667L;
            p.begin(f,f);
            p.finish(f,f,f+1_000_000,true);
        }
        assertEquals(initial,p.offset(true));
        p.refresh(120);
        assertTrue(p.offset(true)<=4_166_667);
    }

    @Test public void steadyFramesCheckPeriodicallyAndLegacyNeverDoubleDraws() {
        VideoPacer p = new VideoPacer();
        long start = 1_000_000_000L;
        int checks=0;
        for (int i=0;i<60;i++) {
            p.begin(start + i * 16_666_667L, true);
            if (p.another(true, 1, 500_000)) {
                checks++;
                assertFalse(p.another(false, 2, 900_000));
            }
        }
        assertEquals(6,checks);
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
        assertFalse(p.another(false,2,400_000));
    }

    @Test public void stallIsBoundedAndEmptyQueueCancelsDebt() {
        VideoPacer p = new VideoPacer();
        p.begin(1,true);
        p.begin(181_000_001,true);
        assertTrue(p.another(true,1,200_000));
        assertTrue(p.another(true,2,400_000));
        assertFalse(p.another(true,3,600_000));
        p.begin(198_000_001,true);
        assertFalse(p.another(true,1,8_000_000));
        assertFalse(p.another(false,1,300_000));
        p.begin(215_000_001,true);
        assertFalse(p.another(true,1,300_000));
        assertEquals(181,p.peakGapMs());
        p.reset();
        assertEquals(0,p.peakGapMs());
    }

    @Test public void alternatingEmptyRefreshesCannotStarveQueueChecks() {
        VideoPacer p=new VideoPacer();
        int checks=0;
        for (int tick=0; tick<600; tick++) {
            p.begin(1+tick*16_666_667L,true);
            if (p.another(tick%2!=0,1,1_000_000)) {
                checks++;
                assertFalse(p.another(false,2,1_800_000));
            }
        }
        assertTrue(checks>=20 && checks<=25);
    }

    @Test public void boundedCatchupOverAnHourOfClockDrift() {
        for (int fps:new int[]{24,30,60}) {
            VideoPacer p=new VideoPacer();
            long period=16_683_350L; // 59.94 Hz display with an independent host clock
            int consumed=0, maxRecovery=0, recovery=0;
            for (int tick=0;tick<216000;tick++) {
                long now=1+tick*period;
                int available=(int)(now*fps/1_000_000_000L);
                // Simulate 500 ms decoder bursts even while the GL thread is on time.
                if (tick%3600<30) { p.begin(now,true); p.another(false,1,500_000); continue; }
                p.begin(now,true);
                int calls=0;
                boolean fresh;
                do {
                    fresh=consumed<available;
                    if (fresh) consumed++;
                    assertTrue(++calls<=4);
                } while (p.another(fresh,calls,calls*1_500_000L));
                if (available>consumed) maxRecovery=Math.max(maxRecovery,++recovery);
                else recovery=0;
            }
            assertTrue("backlog lingered for "+maxRecovery+" refreshes",maxRecovery<=24);
        }
    }

    @Test public void lateReadRetriesAfterBudgetExhaustion() {
        VideoPacer p=new VideoPacer();
        p.begin(1,true);
        p.begin(150_000_000,true);
        assertFalse(p.another(true,1,9_000_000));
        p.begin(166_666_667,true);
        assertTrue(p.another(true,1,2_000_000));
        assertTrue(p.another(true,2,3_000_000));
        assertFalse(p.another(true,3,4_000_000));
        p.begin(183_333_334,true);
        assertTrue(p.another(true,1,2_000_000));
        assertFalse(p.another(false,2,3_000_000));
        p.begin(200_000_001,true);
        assertFalse(p.another(true,1,2_000_000));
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
