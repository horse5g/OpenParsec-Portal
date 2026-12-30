package com.example.parsecdemo;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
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
        if (v.getVisibility()==View.GONE)return null;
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
            android.graphics.Rect visible=new android.graphics.Rect();
            assertTrue(name+" is outside the viewport",v.getGlobalVisibleRect(visible));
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
            View button=find(field("root"),"Session controls");
            assertEquals(step,shown,button!=null && button.isShown());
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

    @Test public void pairingBannerCanBeDismissed() throws Exception {
        activity=(ParsecActivity)inst.startActivitySync(new Intent(inst.getTargetContext(),
                ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.runOnMainSync(()->activity.showPairPrompt("1234 ABCD 5678"));
            inst.waitForIdleSync();
            inst.runOnMainSync(()->{
                assertNotNull(find(field("root"),"Codes match"));
                assertTrue(field("pairPrompt").getWidth()<=field("root").getWidth());
            });
            tap("Cancel");
            inst.runOnMainSync(()->assertNull(field("pairPrompt")));
        } finally {inst.runOnMainSync(activity::finish);}
    }

    @Test public void audioDelayIsSessionOnly() {
        for (int run=0;run<2;run++) {
            activity=(ParsecActivity)inst.startActivitySync(new Intent(inst.getTargetContext(),
                    ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                inst.runOnMainSync(()->build("openSettings"));
                inst.waitForIdleSync();
                inst.runOnMainSync(()->{
                    View root=field("root");
                    find(root,"Stream controls").performClick();
                    com.google.android.material.slider.Slider bar=
                            (com.google.android.material.slider.Slider)find(root,"Audio delay in milliseconds");
                    assertNotNull(bar);
                    assertEquals(0,activity.audioDelayMs());
                    bar.setValue(500);
                    assertEquals(500,activity.audioDelayMs());
                    assertNotNull(find(root,"500 ms"));
                    build("closeSettings");
                    assertEquals(500,activity.audioDelayMs());
                });
            } finally {
                inst.runOnMainSync(activity::finish);
                inst.waitForIdleSync();
            }
        }
    }

    private void pressPad(int id,int code) {
        long now=SystemClock.uptimeMillis();
        KeyEvent key=new KeyEvent(now,now,KeyEvent.ACTION_DOWN,code,0,0,id,0,0,InputDevice.SOURCE_KEYBOARD);
        inst.runOnMainSync(()->{
            assertTrue(activity.dispatchKeyEvent(key));
            assertTrue(activity.dispatchKeyEvent(KeyEvent.changeTimeRepeat(key,now+1,1)));
            assertTrue(activity.dispatchKeyEvent(KeyEvent.changeAction(key,KeyEvent.ACTION_UP)));
        });
        inst.waitForIdleSync();
    }

    private void axis(int id,int axis,float... values) {
        // Keep real neutral reports from interleaving with a simulated gesture.
        inst.runOnMainSync(()->{
            for(float value:values)sendAxis(id,axis,value);
        });
    }

    private void sendAxis(int id,int axis,float value) {
        MotionEvent.PointerCoords coords=new MotionEvent.PointerCoords();
        coords.setAxisValue(axis,value);
        long now=SystemClock.uptimeMillis();
        MotionEvent event=MotionEvent.obtain(now,now,MotionEvent.ACTION_MOVE,1,
                new MotionEvent.PointerProperties[]{new MotionEvent.PointerProperties()},
                new MotionEvent.PointerCoords[]{coords},0,0,1,1,id,0,InputDevice.SOURCE_JOYSTICK,0);
        try {
            assertTrue(MotionEvent.axisToString(axis)+" "+value,activity.dispatchGenericMotionEvent(event));
        } finally { event.recycle(); }
    }

    private void checkPicker(int slot) {
        inst.runOnMainSync(()->{
            String binding=KbmMapper.NAMES[KbmMapper.DEFAULTS[slot]];
            View panel=field("settingsOverlay");
            assertNotNull(panel);
            assertNotNull("No picker for "+slot,find(panel,"←  Controller"));
            assertTrue(activity.getCurrentFocus().isSelected());
            assertEquals(binding,((TextView)activity.getCurrentFocus()).getText().toString());
            assertNull(find(panel,"Stop listening"));
        });
    }

    @Test public void pressToMapAndBrowse() throws Exception {
        int id=PortalGamepadTest.sony();
        Settings settings=new Settings(inst.getTargetContext());
        int[] previous=settings.kbmBindings();
        activity=(ParsecActivity)inst.startActivitySync(new Intent(inst.getTargetContext(),
                ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            settings.saveBindings(KbmMapper.DEFAULTS);
            SystemClock.sleep(550);
            tap("Session controls");
            tap("KBM mappings");
            axis(id,MotionEvent.AXIS_Y,.08f);
            pressPad(id,KeyEvent.KEYCODE_BUTTON_B);
            checkPicker(1);
            input("keyevent DPAD_RIGHT");
            pressPad(id,KeyEvent.KEYCODE_BUTTON_A);
            assertNotNull(find(field("root"),"Circle, Alt"));
            assertNotNull(find(field("root"),"Stop listening"));
            axis(id,MotionEvent.AXIS_Z,-1,-.8f,0);
            SystemClock.sleep(400);
            checkPicker(21);
            new ConsoleTest().shot(activity,"capture");
            tap("Mouse 4");
            axis(id,MotionEvent.AXIS_RTRIGGER,.7f,0);
            SystemClock.sleep(350);
            checkPicker(16);
            tap("Middle click");
            axis(id,MotionEvent.AXIS_HAT_Y,-1,0);
            SystemClock.sleep(350);
            checkPicker(11);
            mic();
            pressPad(id,KeyEvent.KEYCODE_BUTTON_A);
            SystemClock.sleep(350);
            checkPicker(0);
            tap("P");
            assertArrayEquals(KbmMapper.DEFAULTS,settings.kbmBindings());
            mic();
            assertEquals(find(field("settingsOverlay"),"Save"),activity.getCurrentFocus());
            pressPad(id,KeyEvent.KEYCODE_BUTTON_A);
            assertNull(field("settingsOverlay"));
            int[] bindings=settings.kbmBindings();
            assertEquals(19,bindings[0]);
            assertEquals(226,bindings[1]);
            assertEquals(304,bindings[21]);
            assertEquals(302,bindings[16]);
        } finally {
            settings.saveBindings(previous);
            inst.runOnMainSync(activity::finish);
        }
    }

    @Test public void categoriesAndCrossCategoryShortcut() throws Exception {
        Settings settings=new Settings(inst.getTargetContext());
        int[] previous=settings.kbmBindings();
        activity=(ParsecActivity)inst.startActivitySync(new Intent(inst.getTargetContext(),
                ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            settings.saveBindings(KbmMapper.DEFAULTS);
            SystemClock.sleep(550);
            tap("Session controls");
            tap("KBM mappings");
            tap("Cross");
            assertNull(find(field("root"),"Middle click"));
            int id=PortalGamepadTest.sony();
            pressPad(id,KeyEvent.KEYCODE_BUTTON_R1);
            assertNotNull(find(field("root"),"Middle click"));
            pressPad(id,KeyEvent.KEYCODE_BUTTON_L1);
            tap("Navigation");
            tap("Home");
            assertNotNull(find(field("root"),"Cross, Home"));
            tap("Cross");
            assertNotNull(find(field("root"),"Page down"));
            tap("Function keys");
            new ConsoleTest().shot(activity,"functions28");
            for(int k=1;k<=24;k++)assertNotNull(find(field("root"),"F"+k));
            tap("F24");
            assertNotNull(find(field("root"),"Cross, F24"));
            tap("Cross");
            tap("Shortcuts");
            new ConsoleTest().shot(activity,"shortcuts28");
            tap("Switch windows");
            assertNotNull(find(field("root"),"Cross, Alt + Tab"));
            tap("Circle");
            tap("Combo");
            tap("Ctrl");
            tap("Mouse");
            tap("Right click");
            tap("Apply");
            assertNotNull(find(field("root"),"Circle, Ctrl + Right click"));
            tap("Cancel");
            assertArrayEquals(KbmMapper.DEFAULTS,settings.kbmBindings());
        } finally {
            settings.saveBindings(previous);
            inst.runOnMainSync(activity::finish);
        }
    }

    @Test public void presetsShortcutsAndLocalPreview() throws Exception {
        int id=PortalGamepadTest.sony();
        Settings settings=new Settings(inst.getTargetContext());
        int old=settings.kbmPreset();
        int[][] previous=new int[Settings.PRESETS][];
        for(int i=0;i<previous.length;i++)previous[i]=settings.kbmBindings(i);
        activity=(ParsecActivity)inst.startActivitySync(new Intent(inst.getTargetContext(),
                ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            settings.savePresets(0,new int[][]{KbmMapper.DEFAULTS,KbmMapper.DEFAULTS,KbmMapper.DEFAULTS});
            SystemClock.sleep(550);
            tap("Session controls");
            tap("KBM mappings");
            tap("Preset 2");
            tap("Cross");
            new ConsoleTest().shot(activity,"keyboard28");
            tap("Combo");
            tap("Esc");
            tap("Ctrl");
            tap("Shift");
            new ConsoleTest().shot(activity,"combo28");
            tap("Apply");
            assertNotNull(find(field("root"),"Cross, Ctrl + Shift + Esc"));
            tap("Preset 1");
            assertNotNull(find(field("root"),"Cross, Space"));
            tap("Preset 2");
            new ConsoleTest().shot(activity,"slots28");
            tap("Preview");
            long now=SystemClock.uptimeMillis();
            KeyEvent held=new KeyEvent(now,now,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BUTTON_A,
                    0,0,id,0,0,InputDevice.SOURCE_KEYBOARD);
            inst.runOnMainSync(()->{
                assertTrue(activity.dispatchKeyEvent(held));
                assertTrue(find(field("root"),"Cross, Ctrl + Shift + Esc").isSelected());
                sendAxis(id,MotionEvent.AXIS_RTRIGGER,.85f);
                assertTrue(find(field("root"),"R2, Left click").isSelected());
                sendAxis(id,MotionEvent.AXIS_X,.85f);
                assertTrue(find(field("root"),"Left stick  →, D").isSelected());
            });
            new ConsoleTest().shot(activity,"preview28");
            inst.runOnMainSync(()->{
                assertTrue(activity.dispatchKeyEvent(KeyEvent.changeAction(held,KeyEvent.ACTION_UP)));
                assertFalse(find(field("root"),"Cross, Ctrl + Shift + Esc").isSelected());
            });
            tap("Done");
            assertEquals(0,settings.kbmPreset());
            tap("Save");
            assertEquals(1,settings.kbmPreset());
            assertEquals("Ctrl + Shift + Esc",KbmMapper.name(settings.kbmBindings()[0]));
            assertEquals(44,settings.kbmBindings(0)[0]);
            tap("Session controls");
            tap("KBM mappings");
            tap("Reset");
            tap("Preset 3");
            tap("Cancel");
            assertEquals(1,settings.kbmPreset());
            assertEquals("Ctrl + Shift + Esc",KbmMapper.name(settings.kbmBindings()[0]));
        } finally {
            settings.savePresets(old,previous);
            inst.runOnMainSync(activity::finish);
        }
    }

    @Test public void diagramTargetsAndBack() throws Exception {
        Settings settings=new Settings(inst.getTargetContext());
        int[] previous=settings.kbmBindings();
        activity=(ParsecActivity)inst.startActivitySync(new Intent(inst.getTargetContext(),
                ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            settings.saveBindings(KbmMapper.DEFAULTS);
            SystemClock.sleep(550);
            tap("Session controls");
            tap("KBM mappings");
            new ConsoleTest().shot(activity,"diagram");
            inst.runOnMainSync(()->{
                View panel=field("settingsOverlay");
                for(int i=0;i<KbmMapper.CONTROLS.length;i++) {
                    String name=KbmMapper.CONTROLS[i]+", "+KbmMapper.NAMES[KbmMapper.DEFAULTS[i]];
                    View tile=find(panel,name);
                    assertNotNull(name,tile);
                    assertTrue(((ViewGroup)tile).getChildAt(0) instanceof KbmButtonIcon);
                    KbmDiagram pad=(KbmDiagram)tile.getParent().getParent().getParent();
                    for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
                        MotionEvent e=MotionEvent.obtain(1,1,action,pad.anchorX(i),pad.anchorY(i),0);
                        try { assertTrue(name,pad.dispatchTouchEvent(e)); } finally { e.recycle(); }
                    }
                    assertTrue(name,tile.isSelected());
                    assertNotNull(name,find(panel,"←  Controller"));
                    ((KbmPanel)panel).back();
                    assertTrue(name,tile.getLocalVisibleRect(new android.graphics.Rect()));
                    assertTrue(name,tile.isSelected());
                }
            });
            SystemClock.sleep(400);
            new ConsoleTest().shot(activity,"stick");
            tap("Right stick up");
            checkPicker(23);
            input("keyevent BACK");
            inst.runOnMainSync(()->assertTrue(find(field("settingsOverlay"),"L2, Right click").requestFocusFromTouch()));
            SystemClock.sleep(400);
            new ConsoleTest().shot(activity,"shoulder");
            tap("Left trigger");
            checkPicker(15);
            new ConsoleTest().shot(activity,"keygrid");
            input("keyevent BUTTON_B");
            assertNotNull(find(field("root"),"L2, Right click"));
            inst.runOnMainSync(()->assertTrue(find(field("settingsOverlay"),"Circle, Ctrl").requestFocusFromTouch()));
            SystemClock.sleep(400);
            tap("Circle");
            tap("Mouse");
            tap("Mouse 5");
            assertNotNull(find(field("root"),"Circle, Mouse 5"));
            int w=field("root").getWidth(),h=field("root").getHeight();
            input("swipe "+w/6+" "+h*4/5+" "+w/6+" "+h/4+" 470");
            SystemClock.sleep(500);
            inst.runOnMainSync(()->{
                View panel=field("settingsOverlay");
                assertFalse(find(panel,"Circle, Mouse 5").isSelected());
                int selected=0;
                for(int i=0;i<KbmMapper.CONTROLS.length;i++) {
                    int code=i==1?305:KbmMapper.DEFAULTS[i];
                    View row=find(panel,KbmMapper.CONTROLS[i]+", "+KbmMapper.NAMES[code]);
                    if(row.isSelected()) {
                        selected++;
                        assertTrue(row.getLocalVisibleRect(new android.graphics.Rect()));
                    }
                }
                assertEquals(1,selected);
            });
            tap("Cancel");
            assertArrayEquals(KbmMapper.DEFAULTS,settings.kbmBindings());
        } finally {
            settings.saveBindings(previous);
            inst.runOnMainSync(activity::finish);
        }
    }

    @Test public void mapSaveSwapAndDetach() throws Exception {
        Settings settings=new Settings(inst.getTargetContext());
        int[] previous=settings.kbmBindings();
        activity=(ParsecActivity)inst.startActivitySync(new Intent(inst.getTargetContext(),
                ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            settings.saveBindings(KbmMapper.DEFAULTS);
            SystemClock.sleep(550);
            tap("Session controls");
            new ConsoleTest().shot(activity,"session28");
            tap("Swap to KBM");
            tap("Session controls");
            assertNotNull(find(field("root"),"Swap to gamepad"));
            tap("KBM mappings");
            new ConsoleTest().shot(activity,"kbm");
            tap("Cross");
            tap("P");
            tap("Save");
            assertEquals(19,settings.kbmBindings()[0]);
            tap("Session controls");
            tap("KBM mappings");
            tap("Reset");
            tap("Cancel");
            assertEquals(19,settings.kbmBindings()[0]);
            tap("Session controls");
            tap("Disconnect gamepad");
            tap("Session controls");
            assertNotNull(find(field("root"),"Reconnect gamepad"));
            tap("Swap to gamepad");
            tap("Session controls");
            assertNotNull(find(field("root"),"Disconnect gamepad"));
            assertNotNull(find(field("root"),"Swap to KBM"));
            assertFalse(activity.isFinishing());
        } finally {
            settings.saveBindings(previous);
            inst.runOnMainSync(activity::finish);
        }
    }

    @Test public void overlayTransition() throws Exception {
        try {
            activity=(ParsecActivity)inst.startActivitySync(new Intent(inst.getTargetContext(),
                    ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            SystemClock.sleep(650);
            tap("Session controls");
            inst.runOnMainSync(()->{
                View root=field("root");
                assertNotNull(find(root,"Hide UI"));
                assertNull(find(root,"Select"));
                assertEquals(0f,find(root,"Session controls").getAlpha(),.01f);
            });
            tap("Settings");
            tap("Close");
            inst.runOnMainSync(()->{
                View root=field("root");
                assertNull(find(root,"Hide UI"));
                assertEquals(1f,find(root,"Session controls").getAlpha(),.01f);
            });
        } finally {if(activity!=null)inst.runOnMainSync(activity::finish);}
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
            tap("Settings");
            tap("Touch gamepad");
            tap("Close");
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
