package com.example.parsecdemo;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import parsec.bindings.Parsec;
import static org.junit.Assert.*;

public class ConnectionLifecycleTest {
    private static Field field(String name) throws ReflectiveOperationException {
        Field field = ParsecActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    @Test public void closingDuringApprovalCancelsPollAndDisposesClient() throws Exception {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        CountDownLatch disconnected = new CountDownLatch(1);
        CountDownLatch destroyed = new CountDownLatch(1);
        Parsec pending = new Parsec() {
            @Override public int clientConnectionStatus() { return ConnectionPolicy.APPROVAL; }
            @Override public void clientDestroy() { disconnected.countDown(); }
            @Override public void destroy() { destroyed.countDown(); }
        };
        Method complete = ParsecActivity.class.getDeclaredMethod("completeAttempt", Parsec.class, int.class);
        complete.setAccessible(true);
        ParsecActivity activity = (ParsecActivity) inst.startActivitySync(new Intent(inst.getTargetContext(),
                ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Handler handler = (Handler) field("healthHandler").get(activity);
        Runnable step = (Runnable) field("connectionStep").get(activity);
        inst.runOnMainSync(() -> {
            try {
                field("connection").set(activity, new ConnectionPolicy(true));
                complete.invoke(activity, pending, ConnectionPolicy.APPROVAL);
                if (Build.VERSION.SDK_INT >= 29) assertTrue(handler.hasCallbacks(step));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            } finally {
                activity.finish();
            }
        });
        assertTrue(disconnected.await(5, TimeUnit.SECONDS));
        assertTrue(destroyed.await(5, TimeUnit.SECONDS));
        inst.runOnMainSync(() -> {
            assertTrue(activity.isDestroyed());
            if (Build.VERSION.SDK_INT >= 29) assertFalse(handler.hasCallbacks(step));
        });
    }

    @Test public void closingMenuStartsLinkDeferredByReconnect() {
        // Exercise the activity's real menu and link decisions without
        // opening a socket, changing pairing settings or accessing HID.
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            class Session extends ParsecActivity {
                boolean menu = true, live, focus = true;
                int starts;
                @Override public boolean hasWindowFocus() { return focus; }
                @Override boolean menuOpen() { return menu; }
                @Override boolean linkEnabled() { return live; }
                @Override void startLink(boolean suspended) { starts++; }
            }
            Session session = new Session();
            session.live = true;
            session.updateLink(); // reconnect completes with the menu open
            assertEquals(0, session.starts);
            session.menu = false;
            session.menuChanged();
            assertEquals(1, session.starts);
            session.focus = false;
            session.menuChanged();
            assertEquals(1, session.starts);
            session.focus = true;
            session.live = false;
            session.menuChanged();
            assertEquals(1, session.starts);
        });
    }
}
