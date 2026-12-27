package com.example.parsecdemo;

import org.junit.Test;
import static org.junit.Assert.*;

public class PipelineTest {
    @Test public void stableCadences() {
        for(int rate:PacingReplay.RATES) {
            PacingReplay.Run v=PacingReplay.replay(rate,60000,0,false);
            assertEquals(rate*3.6,v.shown,1);
            assertEquals(0,v.skipped);
            assertTrue(v.probes<19000);
        }
    }
    @Test public void jitterSeekAndClockMismatch() {
        for(int rate:new int[]{0,23976,24000,25000,29970,30000,50000,59940,60000})
            for(int stall:new int[]{100,250,500}) {
                PacingReplay.Run v=PacingReplay.replay(rate,59940,stall,true);
                assertTrue(v.maxCalls<=4);
                assertTrue(v.maxQueued<=36);
                for(int recovery:v.recovery) assertTrue("rate="+rate+" delay="+recovery,recovery<=500);
            }
    }
    @Test public void portalBoundsPhaseWithoutIgnoringDeadlines() {
        DisplayPacer p=new DisplayPacer();
        long f=5_000_000_000L, due=f+19_666_666;
        assertEquals(4_000_000,p.schedulePortal(f,due),1);
        for (int i=0;i<24;i++) p.portalPresentation(27_000_000);
        assertEquals(6_250_000,p.schedulePortal(f,due),1);
        for (int i=0;i<30;i++) p.portalPresentation(20_000_000);
        assertEquals(6_250_000,p.schedulePortal(f,due),1);
        p.portalSubmission(19_000_000,f-16_666_667);
        p.portalSubmission(19_000_000,f-16_666_667);
        assertEquals(4_000_000,p.schedulePortal(f,due),1);
        assertEquals(0,p.schedulePortal(f,f+4_000_000));
        assertEquals(p.offset(true),p.schedulePortal(f,0));
        p.requestDrainTime(true);
        assertEquals(0,p.schedulePortal(f,due));
        p.reset();
        p.refresh(120);
        assertEquals(2_000_000,p.schedulePortal(f,f+9_000_000),1);
    }

    @Test public void portalIgnoresWholeRefreshAndIsolatedOutliers() {
        DisplayPacer p=new DisplayPacer();
        long f=1_000_000_000, due=f+19_666_666, period=p.periodNs();
        for (int i=0;i<24;i++)
            p.portalPresentation((1+i%2)*period+(i<10?7_000_000:3_000_000));
        assertEquals(4_000_000,p.schedulePortal(f,due),1);
        for (int i=0;i<24;i++) p.portalPresentation(2*period+7_000_000);
        assertEquals(6_250_000,p.schedulePortal(f,due),1);
    }

    @Test public void portalBoundsLeadAndReversesWhenTheStreamChanges() {
        DisplayPacer p=new DisplayPacer();
        long f=1_000_000_000, due=f+19_666_666;
        for (int i=0;i<240;i++) p.portalPresentation(25_000_000);
        assertEquals(10_500_000,p.schedulePortal(f,due),1);
        for (int i=0;i<240;i++) p.portalPresentation(17_000_000);
        assertEquals(4_000_000,p.schedulePortal(f,due),1);
    }

    private DisplayPacer fastPortal(int freshMask) {
        DisplayPacer p=new DisplayPacer();
        for (int i=0;i<54;i++) p.portalPresentation(24_000_000);
        for (int i=7;i>=0;i--) {
            long frame=1_000_000_000L-i*p.periodNs();
            p.begin(frame,frame);
            p.finish(frame,frame,frame+3_000_000,(freshMask&(1<<i))!=0);
        }
        return p;
    }

    @Test public void burstReturnsEarlierThenResumesNormalPhase() {
        DisplayPacer p=fastPortal(0xfe);
        long f=1_000_000_000L+p.periodNs(), due=f+19_666_666;
        assertEquals(5_166_667,p.schedulePortal(f,due),2);
        assertEquals(1,p.gapAdvances());
        p.begin(f,f);
        p.finish(f,f,f+3_000_000,true);
        assertEquals(8_500_000,p.schedulePortal(f+p.periodNs(),due+p.periodNs()),2);
        assertEquals(1,p.gapAdvances());
        p.reset();
        assertEquals(0,p.gapAdvances());
        assertEquals(4_000_000,p.schedulePortal(f,due),1);
    }

    @Test public void gapRecoveryHonorsCadenceDrainDeadlineAndBlockedSwaps() {
        long f=1_016_666_667L, due=f+19_666_666;
        for (int mask:new int[]{0xff,0xaa,0x24,0,0xf0})
            assertEquals(8_500_000,fastPortal(mask).schedulePortal(f,due),2);
        DisplayPacer p=fastPortal(0xff);
        assertEquals(5_166_667,p.schedulePortal(f+p.periodNs(),due+p.periodNs()),2);
        p=fastPortal(0xfc);
        assertEquals(1_500_000,p.schedulePortal(f,f+6_000_000));
        p.requestDrainTime(true);
        assertEquals(3_500_000,p.schedulePortal(f,due),2);
        p.requestDrainTime(false);
        p.portalSubmission(20_000_000,f+1_000_000);
        assertEquals(9_333_333,p.schedulePortal(f,due));
        assertEquals(0,p.gapAdvances());
    }

    @Test public void recheckCallbackAgeAfterRepeatedStallsWithBoundedRecovery() {
        DisplayPacer p=new DisplayPacer();
        long f=1_000_000_000L;
        p.portalSubmission(21_000_000,f-20_000_000);
        assertFalse(p.staleAfterStalls(f-21_000_000));
        p.portalSubmission(20_000_000,f);
        assertTrue(p.staleAfterStalls(f-p.periodNs()));
        assertTrue(p.staleAfterStalls(f));
        assertFalse(p.staleAfterStalls(f+1_000_000));
        p.portalSubmission(21_000_000,f+20_000_000);
        p.portalSubmission(22_000_000,f+42_000_000);
        assertFalse(p.staleAfterStalls(f+52_000_000));
        p.portalSubmission(22_000_000,f+65_000_000);
        p.portalSubmission(22_000_000,f+87_000_000);
        p.reset();
        assertFalse(p.staleAfterStalls(f+85_000_000));
    }

    @Test public void blockedSwapRespectsNextConsumerAndFrameDeadline() {
        DisplayPacer p=new DisplayPacer();
        long f=1_000_000_000L;
        p.portalSubmission(22_000_000,f+2_000_000);
        assertEquals(10_333_333,p.schedulePortal(f,f+19_666_666));
        assertEquals(6_500_000,p.schedulePortal(f,f+8_000_000));
        assertEquals(4_000_000,p.schedulePortal(f+p.periodNs(),f+36_333_333),1);
        p.reset();
        assertEquals(4_000_000,p.schedulePortal(f,f+19_666_666),1);
    }

    @Test public void scheduleAndFeedback() {
        DisplayPacer display=new DisplayPacer();
        long start=5_000_000_000L, deadline=start+12_000_000;
        long offset=display.schedule(start,deadline,true);
        assertTrue(offset>0 && offset<10_000_000);
        assertEquals(0,display.remaining(deadline-250_000));
        display.feedback(start+50_000_000,start+33_000_000);
        assertTrue(display.schedule(start,deadline,true)<offset);
        assertEquals(display.offset(true),display.schedule(start,start-1,true));
        assertEquals(0,display.schedule(start,deadline,false));
    }
    @Test public void overlayAndSlowSdk() {
        VideoPacer p=new VideoPacer();
        p.begin(10,true);
        p.recover();
        p.begin(16_666_677,true);
        assertFalse(p.another(true,1,1_500_000,1_000_000));
        assertTrue(p.needsTime());
        p.begin(33_333_344,true);
        assertTrue(p.another(true,1,1_500_000,3_000_000));
        assertFalse(p.another(true,2,5_500_000));
        p.begin(50_000_011,true);
        assertFalse(p.another(true,1,8_000_000));
    }
    @Test public void sparseDesktopAndReturnToMotion() {
        VideoPacer p=new VideoPacer();
        int probes=0;
        for (int k=0;k<3600;k++) {
            p.begin(1+k*16_666_667L,true);
            if (p.another(k%8==0,1,1_000_000)) {
                probes++;
                assertFalse(p.another(false,2,1_200_000));
            }
        }
        assertTrue(probes<125);
        p.recover();
        p.begin(1+3600*16_666_667L,true);
        assertTrue(p.another(true,1,1_000_000));
    }

    @Test public void deadlineLimitedBurst() {
        VideoPacer p=new VideoPacer();
        DisplayPacer d=new DisplayPacer();
        long period=d.periodNs();
        for (int burst:new int[]{6,15,30}) {
            int queue=0, recovered=-1;
            p.reset();
            d.reset();
            for (int k=0;k<360;k++) {
                long tick=1+k*period, due=tick+12_000_000;
                long start=tick+d.schedule(tick,due,true);
                d.begin(tick,start);
                p.begin(start,true,period,d.isLate());
                queue++;
                boolean blocked=k>=250-burst && k<250;
                boolean fresh;
                int calls=0;
                long now=start;
                do {
                    fresh=!blocked && queue>0;
                    if (fresh) queue--;
                    now+=1_500_000;
                    calls++;
                } while(p.another(fresh,calls,now-start,d.remaining(now)));
                assertTrue(calls<=4);
                d.requestDrainTime(p.needsTime());
                d.finish(tick,start,now+300_000,!blocked);
                assertTrue(now+300_000<due);
                if (k>=250 && queue==0 && recovered<0) recovered=k-250;
            }
            assertTrue("recovery ticks "+recovered,recovered>=0 && recovered<=29);
        }
    }

    @Test public void controllerFeedbackDoesNotLeakPreviousEffects() {
        byte[] buffer=new byte[48], frame=new byte[DualSenseReports.OUTPUT];
        frame[0]=4;
        frame[1]=5;
        assertSame(buffer,DualSenseReports.triggers(frame,buffer));
        assertEquals(5,buffer[11]);
        frame[0]=8;
        frame[12]=5;
        assertSame(buffer,DualSenseReports.triggers(frame,buffer));
        assertEquals(0,buffer[11]);
        assertEquals(5,buffer[22]);
        frame[0]=3;
        assertNull(DualSenseReports.triggers(frame,buffer));
    }

    @Test public void timestampsAndBoundedHistory() {
        StreamTiming stats=new StreamTiming();
        stats.enable(true);
        for(int k=1;k<=500;k++) {
            long time=k*16_666_667L;
            stats.frame(time,time+1_000_000);
            stats.presented(time,time+22_000_000,time+21_000_000,16_666_667,0,0);
        }
        assertTrue(stats.detail().contains("22.0 / 22.0 / 22.0"));
        assertTrue(stats.detail().contains("0/500"));
        stats.enable(false);
        assertFalse(stats.detail().contains("22.0"));
        assertEquals("1.0 / 2.0 / 2.0",StreamTiming.percentiles(new long[]{2_000_000,1_000_000},2));
    }

    @Test public void fastStreamCatchesShortBurstsWithoutExtraVideoDrops() {
        PacingReplay.Run fast=PacingReplay.replay(60000,59940,500,true);
        assertTrue(fast.backlogTicks<4000);
        assertTrue(fast.skipped<=6481);
        assertTrue(fast.probes<23000);
        PacingReplay.Run film=PacingReplay.replay(24000,59940,500,true);
        assertTrue(film.skipped<=1183);
        assertTrue(film.probes<=7900);
    }
}
