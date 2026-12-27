package com.example.parsecdemo;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.SystemClock;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import parsec.bindings.Parsec;
import static org.junit.Assert.*;

/** Real Portal GL surface, controlled input stream. No host or login. */
public class StreamPlaybackTest {
    static class Feed extends Parsec {
        final AtomicInteger inputs=new AtomicInteger(), events=new AtomicInteger();
        final CountDownLatch blocked=new CountDownLatch(1);
        final AtomicInteger audio = new AtomicInteger();
        final AtomicInteger draws = new AtomicInteger();
        final CountDownLatch delayed = new CountDownLatch(1);
        volatile int audioWhileBlocked;
        // Synthetic feeds never initialize a native SDK connection. Ignore
        // real touch input while the benchmark owns the screen.
        @Override public int clientSendMouseMotion(boolean relative,int x,int y) { return 0; }
        @Override public int clientSendMouseButton(int button,boolean pressed) { inputs.incrementAndGet(); return 0; }
        @Override public int clientSendMouseWheel(int x,int y) { return 0; }
        @Override public void clientGLDestroy() {}
        @Override public void clientSetDimensions(int w,int h) {}
        @Override public void clientPollEvents() { events.incrementAndGet(); }
        @Override public void clientPollAudio() { audio.incrementAndGet(); }
        @Override public boolean clientGLRenderFrame() {
            int n=draws.incrementAndGet();
            if (n==15) {
                int before=audio.get();
                blocked.countDown();
                SystemClock.sleep(180);
                audioWhileBlocked=audio.get()-before;
                delayed.countDown();
            }
            return n%2==0;
        }
    }

    @Test public void drainHalfSecondWhileStreaming() throws Exception {
        Instrumentation i=InstrumentationRegistry.getInstrumentation();
        ParsecActivity a=(ParsecActivity)i.startActivitySync(new Intent(i.getTargetContext(),
                ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        ClientGLSurface[] views=new ClientGLSurface[1];
        try {
            for(boolean egl:new boolean[]{false,true}) {
                CountDownLatch empty=new CountDownLatch(1);
                AtomicInteger backlog=new AtomicInteger();
                Feed feed=new Feed() {
                    long previous;
                    @Override public boolean clientGLRenderFrame() {
                        long now=System.nanoTime();
                        if(now-previous>=16_666_667L) {
                            backlog.addAndGet(previous==0?1:(int)((now-previous)/16_666_667L));
                            previous=previous==0?now:now-(now-previous)%16_666_667L;
                        }
                        if(backlog.get()>0) {
                            backlog.decrementAndGet();
                            return true;
                        }
                        if(draws.get()>0) empty.countDown();
                        return false;
                    }
                };
                i.runOnMainSync(()->{
                    ClientGLSurface s=views[0]=new ClientGLSurface(a);
                    s.setParsec(feed);
                    s.renderInit(egl);
                    a.setContentView(s);
                });
                SystemClock.sleep(550);
                int before=feed.audio.get();
                long start=SystemClock.elapsedRealtime();
                backlog.addAndGet(30);
                feed.draws.incrementAndGet();
                assertTrue("queue never emptied",empty.await(1,TimeUnit.SECONDS));
                assertTrue("audio stopped",feed.audio.get()>before);
                assertEquals(egl?"EGL":"GL",views[0].rendererName());
                android.util.Log.i("PortalBench","30 queued frames drained in "+
                        (SystemClock.elapsedRealtime()-start)+"ms "+views[0].timingSummary());
                i.runOnMainSync(views[0]::shutdown);
                views[0]=null;
            }
        } finally {
            i.runOnMainSync(()->{ if(views[0]!=null) views[0].shutdown(); a.finish(); });
        }
    }

    @Test public void rendererSetupFailureFallsBack() throws Exception {
        Instrumentation i=InstrumentationRegistry.getInstrumentation();
        ParsecActivity activity=(ParsecActivity)i.startActivitySync(new Intent(i.getTargetContext(),
                ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Settings prefs=new Settings(activity);
        boolean original=prefs.experimentalRenderer();
        ClientGLSurface[] views=new ClientGLSurface[1];
        CountDownLatch drawing=new CountDownLatch(1);
        try {
            i.runOnMainSync(()->{
                ClientGLSurface v=views[0]=new ClientGLSurface(activity);
                v.setParsec(new Feed() {
                    boolean first=true;
                    @Override public void clientSetDimensions(int w,int h) {
                        if (first) { first=false; throw new IllegalStateException("setup failure"); }
                    }
                    @Override public boolean clientGLRenderFrame() {
                        drawing.countDown();
                        return true;
                    }
                });
                v.renderInit(true);
                activity.setContentView(v);
            });
            assertTrue(drawing.await(4,TimeUnit.SECONDS));
            assertEquals("GL",views[0].rendererName());
            assertFalse(prefs.experimentalRenderer());
        } finally {
            i.runOnMainSync(()->{ if(views[0]!=null) views[0].shutdown(); activity.finish(); });
            prefs.experimentalRenderer(original);
        }
    }

    @Test public void timingPreferencesPersist() {
        android.content.Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Settings s=new Settings(c);
        boolean previous=s.presentationTiming(), detail=s.detailedStats();
        try {
            s.presentationTiming(!previous);
            s.detailedStats(!detail);
            Settings restored=new Settings(c);
            assertEquals(!previous,restored.presentationTiming());
            assertEquals(!detail,restored.detailedStats());
        } finally {
            s.presentationTiming(previous);
            s.detailedStats(detail);
        }
    }

    @Test public void pacedSurface() throws Exception { exercise(false); }
    @Test public void experimentalSurface() throws Exception { exercise(true); }

    private void exercise(boolean experimental) throws Exception {
        Instrumentation i=InstrumentationRegistry.getInstrumentation();
        ParsecActivity a=(ParsecActivity)i.startActivitySync(new Intent(i.getTargetContext(),
                ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Feed feed=new Feed();
        ClientGLSurface[] views=new ClientGLSurface[1];
        try {
            i.runOnMainSync(() -> {
                ClientGLSurface s=views[0]=new ClientGLSurface(a);
                s.setParsec(feed);
                s.renderInit(experimental);
                a.setContentView(s);
            });
            ClientGLSurface s=views[0];
            assertTrue(feed.blocked.await(3,TimeUnit.SECONDS));
            int before=feed.events.get();
            i.runOnMainSync(()->{
                s.sendButtonExternal(1,true);
                s.sendButtonExternal(1,false);
                assertEquals(2,feed.inputs.get());
                assertEquals("Input waited for GL",1,feed.delayed.getCount());
            });
            assertTrue(feed.delayed.await(3, TimeUnit.SECONDS));
            assertTrue(feed.events.get()>before);
            assertEquals(experimental?"EGL":"GL",s.rendererName());
            assertTrue("Audio stopped during video stall",feed.audioWhileBlocked>10);
            SystemClock.sleep(450);
            i.runOnMainSync(s::onPause);
            int n=feed.audio.get();
            SystemClock.sleep(100);
            assertEquals(n,feed.audio.get());
            assertTrue(s.peakGapMs()>=175);
            assertTrue(s.framesRenderedSnapshot()>8);
            assertTrue(s.framesRenderedSnapshot()<=feed.draws.get()/2);
            i.runOnMainSync(() -> { s.setLowLatency(false); s.onResume(); });
            SystemClock.sleep(300);
            assertTrue(feed.audio.get()>n);
            if (experimental) {
                i.runOnMainSync(()->((PortalEglView)s.getChildAt(0)).recreateForTest());
                long frames=s.framesRenderedSnapshot();
                SystemClock.sleep(350);
                assertTrue(s.framesRenderedSnapshot()>frames);
            }
            i.runOnMainSync(() -> s.setParsec(null));
            n=feed.audio.get();
            SystemClock.sleep(100);
            assertEquals(n,feed.audio.get());
            for (int k=0;k<4;k++) {
                Feed next=new Feed();
                i.runOnMainSync(()->s.setParsec(next));
                SystemClock.sleep(110);
                i.runOnMainSync(()->s.setParsec(null));
                assertTrue(next.events.get()>0 && next.audio.get()>0);
                int polls=next.events.get();
                SystemClock.sleep(40);
                assertEquals(polls,next.events.get());
            }
        } finally {
            i.runOnMainSync(() -> {
                if (views[0]!=null) views[0].shutdown();
                a.finish();
            });
        }
    }
}
