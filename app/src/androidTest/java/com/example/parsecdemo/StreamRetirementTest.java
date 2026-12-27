package com.example.parsecdemo;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.SystemClock;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;

/** Hold an SDK draw across the retirement timeout, without connecting to a host. */
public class StreamRetirementTest {
    @Test public void blockedStandardDraw() throws Exception { exercise(false); }
    @Test public void blockedEglDraw() throws Exception { exercise(true); }

    private void exercise(boolean egl) throws Exception {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        ParsecActivity activity = (ParsecActivity) inst.startActivitySync(new Intent(inst.getTargetContext(),
                ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        ExecutorService worker = Executors.newSingleThreadExecutor();
        CountDownLatch entered = new CountDownLatch(1), unblock = new CountDownLatch(1);
        CountDownLatch timeout = new CountDownLatch(1), retired = new CountDownLatch(1);
        CountDownLatch responsive = new CountDownLatch(1), replacement = new CountDownLatch(1);
        AtomicInteger releases = new AtomicInteger();
        StreamPlaybackTest.Feed client = new StreamPlaybackTest.Feed() {
            @Override public boolean clientGLRenderFrame() {
                // Let Android finish its initial surface resize before blocking.
                if (draws.incrementAndGet() < 8) return true;
                entered.countDown();
                try { unblock.await(8, TimeUnit.SECONDS); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                return true;
            }
            @Override public void clientGLDestroy() { releases.incrementAndGet(); }
        };
        ClientGLSurface[] holder = new ClientGLSurface[1];
        boolean requested = false;
        try {
            inst.runOnMainSync(() -> {
                ClientGLSurface view = holder[0] = new ClientGLSurface(activity);
                view.setParsec(client);
                view.renderInit(egl);
                activity.setContentView(view);
            });
            assertTrue(entered.await(4, TimeUnit.SECONDS));
            ClientGLSurface view = holder[0];
            assertEquals(egl ? "EGL" : "GL", view.rendererName());
            requested = true;
            activity.runOnUiThread(() -> {
                view.retireClient(worker, 100, timeout::countDown, retired::countDown);
                view.post(responsive::countDown);
                view.sendKbmButton(1, true);
            });
            assertTrue("UI waited for draw", responsive.await(1, TimeUnit.SECONDS));
            assertTrue(timeout.await(1, TimeUnit.SECONDS));
            CountDownLatch inputReturned = new CountDownLatch(1);
            activity.runOnUiThread(() -> {
                view.sendScrollDelta(0, 1);
                inputReturned.countDown();
            });
            assertTrue("Input waited for retirement", inputReturned.await(1, TimeUnit.SECONDS));
            assertEquals(0, client.inputs.get());
            assertEquals(0, releases.get());
            assertEquals("Released a client still in use", 1, retired.getCount());
            int audio = client.audio.get(), events = client.events.get();
            SystemClock.sleep(100);
            assertEquals(audio, client.audio.get());
            assertEquals(events, client.events.get());
            unblock.countDown();
            assertTrue(retired.await(3, TimeUnit.SECONDS));
            if (egl) assertEquals(1, releases.get());

            inst.runOnMainSync(() -> view.setParsec(new StreamPlaybackTest.Feed() {
                @Override public boolean clientGLRenderFrame() {
                    replacement.countDown();
                    return true;
                }
            }));
            assertTrue("Replacement never drew", replacement.await(3, TimeUnit.SECONDS));
        } finally {
            unblock.countDown();
            boolean safe = !requested || retired.await(3, TimeUnit.SECONDS);
            inst.runOnMainSync(() -> {
                if (safe && holder[0] != null) holder[0].shutdown();
                activity.finish();
            });
            worker.shutdown();
        }
    }
}
