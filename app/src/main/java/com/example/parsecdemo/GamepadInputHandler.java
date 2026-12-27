package com.example.parsecdemo;

import android.content.Context;
import android.hardware.input.InputManager;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import parsec.bindings.Parsec;

/** Per-session translation of Android gamepad reports, including the Portal's
 * composite keyboard/gamepad/joystick device. No global key capture. */
final class GamepadInputHandler implements InputManager.InputDeviceListener {
    private final GamepadBridge.Source pad;
    private InputManager manager;
    private int active = -1;
    private int keys, hat;

    GamepadInputHandler(GamepadBridge.Source pad) { this.pad = pad; }

    void start(Context context) {
        manager = context.getSystemService(InputManager.class);
        manager.registerInputDeviceListener(this, null);
    }

    void stop() {
        if (manager != null) manager.unregisterInputDeviceListener(this);
        manager = null;
        release();
    }

    void release() {
        keys = hat = 0;
        active = -1;
        pad.release();
    }

    @Override public void onInputDeviceAdded(int id) {}
    @Override public void onInputDeviceRemoved(int id) {
        if (id == active) release();
    }
    @Override public void onInputDeviceChanged(int id) {
        if (id == active) {
            InputDevice d = InputDevice.getDevice(id);
            if (!isPad(d) || !d.isEnabled()) release();
        }
    }

    static boolean isPad(InputDevice device) {
        return device != null && !device.isVirtual()
                && (device.supportsSource(InputDevice.SOURCE_GAMEPAD)
                || device.supportsSource(InputDevice.SOURCE_JOYSTICK));
    }

    private void select(int id) {
        if (active != id) {
            release();
            active = id;
        }
    }

    static boolean isControllerKey(KeyEvent ev) {
        // The event itself may be tagged KEYBOARD or DPAD even when the
        // issuing device has gamepad capabilities.
        return isPad(ev.getDevice()) || ev.isFromSource(InputDevice.SOURCE_GAMEPAD)
                || ev.isFromSource(InputDevice.SOURCE_JOYSTICK);
    }

    boolean handleKeyEvent(KeyEvent ev) {
        if (!isControllerKey(ev)) return false;
        InputDevice dev = ev.getDevice();
        int code = ev.getKeyCode();
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;
        if (!down && ev.getAction() != KeyEvent.ACTION_UP) return false;
        if (code == KeyEvent.KEYCODE_BUTTON_L2 || code == KeyEvent.KEYCODE_BUTTON_R2) {
            boolean left = code == KeyEvent.KEYCODE_BUTTON_L2;
            // DualSense also sends a digital key when the analog trigger moves.
            // Only use the digital fallback on devices with no analog range.
            if (!has(dev, left ? MotionEvent.AXIS_LTRIGGER : MotionEvent.AXIS_RTRIGGER)
                    && !has(dev, left ? MotionEvent.AXIS_BRAKE : MotionEvent.AXIS_GAS)) {
                select(ev.getDeviceId());
                pad.onAxis(left ? Parsec.GAMEPAD_AXIS_TRIGGERL : Parsec.GAMEPAD_AXIS_TRIGGERR,
                        down ? 32767 : 0);
            }
            return true;
        }
        int button = mapKey(code);
        if (button < 0) return false;
        select(ev.getDeviceId());
        int bit = 1 << button;
        keys = down ? keys | bit : keys & ~bit;
        pad.onButton(button, ((keys | hat) & bit) != 0);
        return true;
    }

    boolean handleMotionEvent(MotionEvent ev) {
        if (ev.getActionMasked() != MotionEvent.ACTION_MOVE
                || !ev.isFromSource(InputDevice.SOURCE_JOYSTICK)) return false;
        InputDevice dev = ev.getDevice();
        if (dev == null) return false;
        select(ev.getDeviceId());
        stick(dev, ev, MotionEvent.AXIS_X, Parsec.GAMEPAD_AXIS_LX);
        stick(dev, ev, MotionEvent.AXIS_Y, Parsec.GAMEPAD_AXIS_LY);
        boolean z = usesZ(dev);
        stick(dev, ev, z ? MotionEvent.AXIS_Z : MotionEvent.AXIS_RX, Parsec.GAMEPAD_AXIS_RX);
        stick(dev, ev, z ? MotionEvent.AXIS_RZ : MotionEvent.AXIS_RY, Parsec.GAMEPAD_AXIS_RY);
        trigger(dev, ev, MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE, Parsec.GAMEPAD_AXIS_TRIGGERL);
        trigger(dev, ev, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS, Parsec.GAMEPAD_AXIS_TRIGGERR);

        float x = ev.getAxisValue(MotionEvent.AXIS_HAT_X);
        float y = ev.getAxisValue(MotionEvent.AXIS_HAT_Y);
        hat = (x < -.5f ? 1 << Parsec.GAMEPAD_BUTTON_DPAD_LEFT : 0)
                | (x > .5f ? 1 << Parsec.GAMEPAD_BUTTON_DPAD_RIGHT : 0)
                | (y < -.5f ? 1 << Parsec.GAMEPAD_BUTTON_DPAD_UP : 0)
                | (y > .5f ? 1 << Parsec.GAMEPAD_BUTTON_DPAD_DOWN : 0);
        for (int b = Parsec.GAMEPAD_BUTTON_DPAD_UP; b <= Parsec.GAMEPAD_BUTTON_DPAD_RIGHT; b++)
            pad.onButton(b, ((keys | hat) & (1 << b)) != 0);
        return true;
    }

    private static boolean has(InputDevice dev, int axis) {
        return dev != null && dev.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK) != null;
    }

    static int scale(float value, float flat) {
        // The Portal reports zero flat even though the sticks drift slightly.
        float dead = Math.min(.95f, Math.max(.055f, flat));
        float magnitude = Math.min(1f, Math.max(0f, (Math.abs(value) - dead) / (1f - dead)));
        return Math.round(Math.copySign(magnitude, value) * 32767f);
    }

    private void stick(InputDevice dev, MotionEvent ev, int axis, int target) {
        InputDevice.MotionRange range = dev.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK);
        if (range != null) pad.onAxis(target, scale(ev.getAxisValue(axis), range.getFlat()));
    }

    private void trigger(InputDevice dev, MotionEvent ev, int axis, int fallback, int target) {
        if (!has(dev, axis) && !has(dev, fallback)) return;
        float value = Math.max(ev.getAxisValue(axis), ev.getAxisValue(fallback));
        pad.onAxis(target, Math.round(Math.max(0f, Math.min(1f, value)) * 32767f));
    }

    static boolean usesZ(InputDevice dev) {
        return has(dev, MotionEvent.AXIS_Z) && has(dev, MotionEvent.AXIS_RZ);
    }

    static int mapKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BUTTON_A: return Parsec.GAMEPAD_BUTTON_A;
            case KeyEvent.KEYCODE_BUTTON_B: return Parsec.GAMEPAD_BUTTON_B;
            case KeyEvent.KEYCODE_BUTTON_X: return Parsec.GAMEPAD_BUTTON_X;
            case KeyEvent.KEYCODE_BUTTON_Y: return Parsec.GAMEPAD_BUTTON_Y;
            case KeyEvent.KEYCODE_BUTTON_L1: return Parsec.GAMEPAD_BUTTON_LSHOULDER;
            case KeyEvent.KEYCODE_BUTTON_R1: return Parsec.GAMEPAD_BUTTON_RSHOULDER;
            case KeyEvent.KEYCODE_BUTTON_THUMBL: return Parsec.GAMEPAD_BUTTON_LSTICK;
            case KeyEvent.KEYCODE_BUTTON_THUMBR: return Parsec.GAMEPAD_BUTTON_RSTICK;
            case KeyEvent.KEYCODE_BUTTON_START: return Parsec.GAMEPAD_BUTTON_START;
            case KeyEvent.KEYCODE_BUTTON_SELECT: return Parsec.GAMEPAD_BUTTON_BACK;
            case KeyEvent.KEYCODE_BUTTON_MODE: return Parsec.GAMEPAD_BUTTON_GUIDE;
            // Some Android-as-gamepad sources fire DPad as discrete key events
            // (rather than HAT axis), so handle both paths.
            case KeyEvent.KEYCODE_DPAD_UP: return Parsec.GAMEPAD_BUTTON_DPAD_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return Parsec.GAMEPAD_BUTTON_DPAD_DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return Parsec.GAMEPAD_BUTTON_DPAD_LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return Parsec.GAMEPAD_BUTTON_DPAD_RIGHT;
            default: return -1;
        }
    }
}
