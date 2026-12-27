package com.example.parsecdemo;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import static org.junit.Assert.*;

/** Exercise the real menu without a host login or sending input to a stream. */
public class SessionUiTest {
    private final Instrumentation inst = InstrumentationRegistry.getInstrumentation();
    private ParsecActivity activity;

    private View field(String name) {
        try {
            Field f = ParsecActivity.class.getDeclaredField(name);
            f.setAccessible(true);
            return (View) f.get(activity);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private void build(String name) {
        try {
            Method m = ParsecActivity.class.getDeclaredMethod(name);
            m.setAccessible(true);
            m.invoke(activity);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private View find(View v, String name) {
        if (name.contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription())
                || (v instanceof TextView && name.contentEquals(((TextView)v).getText()))) return v;
        if (v instanceof ViewGroup children) {
            for (int i=0; i<children.getChildCount(); i++) {
                View hit = find(children.getChildAt(i), name);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    private void input(String command) throws Exception {
        try (ParcelFileDescriptor.AutoCloseInputStream in = new ParcelFileDescriptor.AutoCloseInputStream(
                inst.getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
                        .executeShellCommand("input " + command))) {
            while (in.read() != -1) {}
        }
        SystemClock.sleep(350);
        inst.waitForIdleSync();
    }

    private void tap(String name) throws Exception {
        int[] xy = new int[2];
        inst.runOnMainSync(() -> {
            View v = find(field("root"),name);
            assertNotNull(name, v);
            assertTrue(name,v.isShown());
            v.getLocationOnScreen(xy);
            xy[0]+=v.getWidth()/2;
            xy[1]+=v.getHeight()/2;
        });
        input("tap "+xy[0]+" "+xy[1]);
    }

    private void checkControls(String step, boolean shown) {
        inst.runOnMainSync(() -> {
            assertFalse(activity.isFinishing());
            assertFalse(activity.isDestroyed());
            assertEquals(step,shown,find(field("root"),"Session controls").isShown());
            for (String name : new String[]{"mouseButtonRow","keyboardButton","virtualGamepad","statsView"})
                assertEquals(name,shown,field(name).isShown());
            assertNull(find(field("root"),"Hide UI"));
        });
    }

    // Deliver only to our window. Never send a mute command to Android.
    private void mic() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice dev = InputDevice.getDevice(id);
            if (dev == null || dev.getVendorId()!=0x054c || dev.getProductId()!=0x0ce6) continue;
            long now = SystemClock.uptimeMillis();
            KeyEvent key = new KeyEvent(now,now,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_MUTE,
                    0,0,id,113,0,InputDevice.SOURCE_KEYBOARD);
            inst.runOnMainSync(() -> assertTrue(activity.dispatchKeyEvent(key)));
            SystemClock.sleep(330);
            inst.runOnMainSync(() -> {
                assertTrue(activity.dispatchKeyEvent(KeyEvent.changeTimeRepeat(key,SystemClock.uptimeMillis(),1)));
                assertTrue(activity.dispatchKeyEvent(KeyEvent.changeAction(key,KeyEvent.ACTION_UP)));
            });
            inst.waitForIdleSync();
            return;
        }
        fail("Portal controller not attached");
    }

    @Test public void hideAndRestore() throws Exception {
        Settings settings = new Settings(inst.getTargetContext());
        boolean stats = settings.showStats();
        settings.showStats(true);
        try {
            activity = (ParsecActivity)inst.startActivitySync(new Intent(inst.getTargetContext(),
                    ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            SystemClock.sleep(550);
            inst.runOnMainSync(() -> {
                build("buildMouseButtonRow");
                build("buildKeyboardCapture");
                build("buildKeyboardButton");
                build("buildImeAccessoryBar");
                build("syncStatsHud");
            });
            inst.waitForIdleSync();
            tap("Session controls");
            tap("Show gamepad");
            checkControls("initial",true);
            mic();
            inst.runOnMainSync(() -> assertNotNull(find(field("root"),"Hide UI")));
            input("keyevent DPAD_DOWN");
            input("keyevent BUTTON_A");
            checkControls("hide",false);
            mic();
            inst.runOnMainSync(() -> assertNotNull(find(field("root"),"Show UI")));
            mic();
            inst.runOnMainSync(() -> assertNull(find(field("root"),"Show UI")));
            checkControls("mic toggle",false);
            mic();
            input("tap 200 300");
            inst.runOnMainSync(() -> assertNull(find(field("root"),"Close session menu")));
            checkControls("outside tap",false);
            mic();
            input("keyevent BUTTON_B");
            inst.runOnMainSync(() -> assertNull(find(field("root"),"Show UI")));
            checkControls("circle",false);
            assertFalse(settings.noOverlay());
            assertTrue(settings.showStats());
            int y = field("root").getHeight()/2;
            input("swipe 2 "+y+" 22 "+y+" 100");
            checkControls("short edge movement",false);
            input("swipe 2 "+y+" 460 "+y+" 260");
            checkControls("edge swipe",true);
            tap("Session controls");
            tap("Hide UI");
            checkControls("hide again",false);
            int w = field("root").getWidth();
            input("swipe "+(w-2)+" "+y+" "+(w-460)+" "+y+" 260");
            checkControls("right edge swipe",true);
            tap("Session controls");
            tap("Hide UI");
            checkControls("hide before Back",false);
            input("keyevent BACK");
            checkControls("back key",true);
        } finally {
            if (activity != null) inst.runOnMainSync(activity::finish);
            settings.showStats(stats);
        }
    }
}
