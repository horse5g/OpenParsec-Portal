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
        final AtomicInteger audio = new AtomicInteger();
        final AtomicInteger draws = new AtomicInteger();
        final CountDownLatch delayed = new CountDownLatch(1);
        volatile int audioWhileBlocked;
        @Override public void clientGLDestroy() {}
        @Override public void clientSetDimensions(int w,int h) {}
        @Override public void clientPollEvents() {}
        @Override public void clientPollAudio() { audio.incrementAndGet(); }
        @Override public boolean clientGLRenderFrame() {
            int n=draws.incrementAndGet();
            if (n==15) {
                int before=audio.get();
                SystemClock.sleep(180);
                audioWhileBlocked=audio.get()-before;
                delayed.countDown();
            }
            return n%2==0;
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
            assertTrue(feed.delayed.await(3, TimeUnit.SECONDS));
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
            i.runOnMainSync(() -> s.setParsec(null));
            n=feed.audio.get();
            SystemClock.sleep(100);
            assertEquals(n,feed.audio.get());
        } finally {
            i.runOnMainSync(() -> {
                if (views[0]!=null) views[0].shutdown();
                a.finish();
            });
        }
    }
}
