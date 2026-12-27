package com.example.parsecdemo;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.ViewGroup;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;

/** Exercise real touch delivery and delayed releases without a host. */
public class StreamClicksTest {
    private static class Mouse extends StreamPlaybackTest.Feed {
        final List<Integer> buttons = new ArrayList<>();
        long down, up;
        @Override public int clientSendMouseButton(int button, boolean pressed) {
            buttons.add(pressed ? button : -button);
            if (pressed) down = SystemClock.uptimeMillis();
            else up = SystemClock.uptimeMillis();
            return 0;
        }
    }

    private final Instrumentation inst = InstrumentationRegistry.getInstrumentation();
    private ParsecActivity activity;
    private ClientGLSurface view;
    private final Mouse mouse = new Mouse();

    @Before public void open() {
        activity = (ParsecActivity) inst.startActivitySync(new Intent(inst.getTargetContext(),
                ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.runOnMainSync(() -> {
            view = new ClientGLSurface(activity);
            activity.addContentView(view, new ViewGroup.LayoutParams(400, 400));
            view.setParsec(mouse);
            view.setTrackpadMode(false);
        });
    }

    @After public void close() {
        inst.runOnMainSync(() -> {
            view.shutdown();
            activity.finish();
        });
    }

    private void touch(int action) {
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, 50, 50, 0);
        try { view.onTouchEvent(event); }
        finally { event.recycle(); }
    }

    @Test public void cancelledDirectTouchDoesNotClick() {
        inst.runOnMainSync(() -> {
            touch(MotionEvent.ACTION_DOWN);
            touch(MotionEvent.ACTION_CANCEL);
        });
        SystemClock.sleep(100);
        inst.runOnMainSync(() -> assertTrue(mouse.buttons.isEmpty()));
    }

    @Test public void fastDirectTapHoldsForWindows() {
        inst.runOnMainSync(() -> {
            touch(MotionEvent.ACTION_DOWN);
            touch(MotionEvent.ACTION_UP);
            assertEquals(Arrays.asList(1), mouse.buttons);
        });
        SystemClock.sleep(100);
        inst.runOnMainSync(() -> {
            assertEquals(Arrays.asList(1, -1), mouse.buttons);
            assertTrue(mouse.up - mouse.down >= 20);
        });
    }

    @Test public void tapReleaseCannotEndNextDrag() {
        inst.runOnMainSync(() -> {
            view.setTrackpadMode(true);
            touch(MotionEvent.ACTION_DOWN);
            touch(MotionEvent.ACTION_UP);
            touch(MotionEvent.ACTION_DOWN);
        });
        SystemClock.sleep(100);
        inst.runOnMainSync(() -> {
            assertEquals(Arrays.asList(1, -1, 1), mouse.buttons);
            touch(MotionEvent.ACTION_CANCEL);
            assertEquals(Arrays.asList(1, -1, 1, -1), mouse.buttons);
        });
    }

    @Test public void pauseAndReconnectDrainOnlyTheOldSession() {
        Mouse next = new Mouse();
        inst.runOnMainSync(() -> {
            view.tapButton(2);
            view.onPause();
            assertEquals(Arrays.asList(2, -2), mouse.buttons);
            view.onResume();
            view.tapButton(3);
            touch(MotionEvent.ACTION_DOWN);
            view.setParsec(null);
            view.setParsec(next);
            assertEquals(Arrays.asList(2, -2, 3, -3), mouse.buttons);
        });
        SystemClock.sleep(100);
        inst.runOnMainSync(() -> assertTrue(next.buttons.isEmpty()));
    }

    private void hardware(int action, int buttons) {
        MotionEvent.PointerProperties pointer = new MotionEvent.PointerProperties();
        pointer.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        pointer.id = 0;
        MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
        coords.x = coords.y = 50;
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, 1,
                new MotionEvent.PointerProperties[]{pointer}, new MotionEvent.PointerCoords[]{coords},
                0, buttons, 1, 1, 0, 0, InputDevice.SOURCE_MOUSE, 0);
        try { view.onTouchEvent(event); }
        finally { event.recycle(); }
    }

    @Test public void hardwareRowAndKbmReleaseOnlyTheirOwnButtons() {
        inst.runOnMainSync(() -> {
            hardware(MotionEvent.ACTION_DOWN, MotionEvent.BUTTON_PRIMARY);
            view.sendButtonExternal(1, true);
            view.sendKbmButton(1, true);
            view.sendKbmButton(1, true);
            hardware(MotionEvent.ACTION_CANCEL, MotionEvent.BUTTON_PRIMARY);
            view.sendButtonExternal(1, false);
            assertEquals(Arrays.asList(1), mouse.buttons);
            view.sendKbmButton(1, false);
            view.sendKbmButton(1, false);
            assertEquals(Arrays.asList(1, -1), mouse.buttons);

            view.sendKbmButton(3, true);
            hardware(MotionEvent.ACTION_DOWN, MotionEvent.BUTTON_SECONDARY);
            view.sendKbmButton(3, false);
            assertEquals(Arrays.asList(1, -1, 3), mouse.buttons);
            hardware(MotionEvent.ACTION_UP, 0);
            assertEquals(Arrays.asList(1, -1, 3, -3), mouse.buttons);
        });
    }

    @Test public void touchReleaseCannotInterruptKbmAndPauseClearsAllOwners() {
        inst.runOnMainSync(() -> {
            view.tapButton(1);
            view.sendKbmButton(1, true);
        });
        SystemClock.sleep(100);
        inst.runOnMainSync(() -> {
            assertEquals(Arrays.asList(1), mouse.buttons);
            view.sendButtonExternal(1, true);
            view.sendKbmButton(5, true);
            view.onPause();
            assertEquals(Arrays.asList(1, 5, -1, -5), mouse.buttons);
            view.onResume();
            view.sendKbmButton(1, true);
            view.sendKbmButton(1, false);
            assertEquals(Arrays.asList(1, 5, -1, -5, 1, -1), mouse.buttons);
        });
    }

    @Test public void kbmReleaseCannotInterruptTouchDrag() {
        inst.runOnMainSync(() -> {
            view.setTrackpadMode(true);
            touch(MotionEvent.ACTION_DOWN);
            touch(MotionEvent.ACTION_UP);
            touch(MotionEvent.ACTION_DOWN);
            view.sendKbmButton(1, true);
            view.sendKbmButton(1, false);
            assertEquals(Arrays.asList(1, -1, 1), mouse.buttons);
            touch(MotionEvent.ACTION_CANCEL);
            assertEquals(Arrays.asList(1, -1, 1, -1), mouse.buttons);
        });
    }
}
