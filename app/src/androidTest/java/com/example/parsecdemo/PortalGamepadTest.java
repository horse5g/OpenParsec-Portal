package com.example.parsecdemo;

import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import org.junit.Test;

import static org.junit.Assert.*;
import static parsec.bindings.Parsec.*;

/** Uses the connected Portal's real InputDevice ranges. No events are injected
 * into Android or a remote session. Only the output sink is replaced. */
public class PortalGamepadTest implements GamepadBridge.Output {
    private final boolean[] buttons = new boolean[15];
    private final int[] axes = new int[6];
    private final GamepadBridge bridge = new GamepadBridge(this);
    private final GamepadInputHandler input = new GamepadInputHandler(bridge.physical);

    public int button(int id, int code, boolean pressed) {
        assertEquals(1, id);
        buttons[code] = pressed;
        return 0;
    }

    public int axis(int id, int code, int value) {
        assertEquals(1, id);
        axes[code] = value;
        return 0;
    }

    public void unplug(int id) { fail("Unexpected unplug"); }

    static int sony() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (GamepadInputHandler.isPad(d) && d.getVendorId() == 0x054c && d.getProductId() == 0x0ce6)
                return id;
        }
        org.junit.Assume.assumeTrue("Portal controller not connected", false);
        return -1;
    }

    @Test public void keyboardTaggedCrossAndDpadFromCompositeDevice() {
        int id = sony();
        KeyEvent cross = new KeyEvent(1, 1, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A,
                0, 0, id, 0, 0, InputDevice.SOURCE_KEYBOARD);
        assertTrue(input.handleKeyEvent(cross));
        assertTrue(buttons[GAMEPAD_BUTTON_A]);
        assertTrue(input.handleKeyEvent(KeyEvent.changeAction(cross, KeyEvent.ACTION_UP)));
        assertFalse(buttons[GAMEPAD_BUTTON_A]);
        KeyEvent right = new KeyEvent(1, 1, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT,
                0, 0, id, 0, 0, InputDevice.SOURCE_DPAD);
        assertTrue(input.handleKeyEvent(right));
        assertTrue(buttons[GAMEPAD_BUTTON_DPAD_RIGHT]);
        input.onInputDeviceRemoved(id);
        assertFalse(buttons[GAMEPAD_BUTTON_DPAD_RIGHT]);
        assertFalse(input.handleKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)));
    }

    @Test public void mappedControllerWithUsbSuspended() {
        int id=sony();
        java.util.List<String> events=new java.util.ArrayList<>();
        int[] bindings=KbmMapper.DEFAULTS.clone();
        bindings[GAMEPAD_BUTTON_A]=19; // P
        KbmMapper mapper=new KbmMapper(bindings,new KbmMapper.Output() {
            public void key(int code,boolean on){events.add("key "+code+" "+on);}
            public void click(int code,boolean on){events.add("click "+code+" "+on);}
            public void move(int x,int y){events.add("move "+Integer.signum(x));}
            public void scroll(int step){fail("unexpected scroll");}
            public void requestTick(){}
        });
        bridge.passthrough(true);
        bridge.keyboard(mapper);
        KeyEvent cross=new KeyEvent(1,1,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BUTTON_A,
                0,0,id,0,0,InputDevice.SOURCE_KEYBOARD);
        assertTrue(input.handleKeyEvent(cross));
        MotionEvent.PointerProperties p=new MotionEvent.PointerProperties();
        MotionEvent.PointerCoords coords=new MotionEvent.PointerCoords();
        coords.y=-1;
        coords.setAxisValue(MotionEvent.AXIS_Z,1);
        coords.setAxisValue(MotionEvent.AXIS_RTRIGGER,1);
        MotionEvent e=MotionEvent.obtain(1,1,MotionEvent.ACTION_MOVE,1,
                new MotionEvent.PointerProperties[]{p},new MotionEvent.PointerCoords[]{coords},
                0,0,1,1,id,0,InputDevice.SOURCE_JOYSTICK,0);
        try {
            assertTrue(input.handleMotionEvent(e));
            mapper.tick(1000000000L);
            input.onInputDeviceRemoved(id);
            mapper.tick(1016666667L);
            assertEquals(java.util.Arrays.asList("key 19 true","key 26 true","click 1 true",
                    "move 1","key 19 false","click 1 false","key 26 false"),events);
            assertArrayEquals(new int[6],axes);
            assertArrayEquals(new boolean[15],buttons);
        } finally {e.recycle();}
    }

    @Test public void sticksHatTriggersAndDisconnect() {
        int id = sony();
        MotionEvent.PointerProperties p = new MotionEvent.PointerProperties();
        p.id = 0;
        MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
        coords.x = 1; coords.y = -1;
        coords.setAxisValue(MotionEvent.AXIS_Z, -1);
        coords.setAxisValue(MotionEvent.AXIS_RZ, 1);
        coords.setAxisValue(MotionEvent.AXIS_HAT_X, -1);
        coords.setAxisValue(MotionEvent.AXIS_HAT_Y, 1);
        coords.setAxisValue(MotionEvent.AXIS_LTRIGGER, .5f);
        coords.setAxisValue(MotionEvent.AXIS_GAS, 1);
        MotionEvent e = MotionEvent.obtain(1, 1, MotionEvent.ACTION_MOVE, 1,
                new MotionEvent.PointerProperties[]{p}, new MotionEvent.PointerCoords[]{coords},
                0, 0, 1, 1, id, 0, InputDevice.SOURCE_JOYSTICK, 0);
        try {
            assertTrue(input.handleMotionEvent(e));
            assertArrayEquals(new int[]{32767,-32767,-32767,32767,16384,32767},axes);
            assertTrue(buttons[GAMEPAD_BUTTON_DPAD_LEFT]);
            assertTrue(buttons[GAMEPAD_BUTTON_DPAD_DOWN]);
            input.onInputDeviceRemoved(id);
            assertArrayEquals(new int[6],axes);
            assertFalse(buttons[GAMEPAD_BUTTON_DPAD_LEFT]);
            assertFalse(buttons[GAMEPAD_BUTTON_DPAD_DOWN]);
            assertTrue(input.handleMotionEvent(e));
            assertTrue(buttons[GAMEPAD_BUTTON_DPAD_LEFT]);
        } finally { e.recycle(); }
    }
}
