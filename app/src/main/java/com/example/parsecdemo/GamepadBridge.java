package com.example.parsecdemo;

import java.util.Arrays;

/**
 * Both input paths share the original touch controller's Parsec ID. Separate
 * state prevents idle sticks or a release on one pad from clearing the other.
 * Called on the activity's main thread only.
 */
final class GamepadBridge {
    static final int ID = 1;
    interface Output {
        int button(int id, int button, boolean pressed);
        int axis(int id, int axis, int value);
        void unplug(int id);
    }

    private final Output out;
    private final boolean[] sentButtons = new boolean[15];
    private final int[] sentAxes = new int[6];
    final Source physical = new Source();
    final Source touch = new Source();
    private boolean attached;
    private boolean passthrough;

    void passthrough(boolean active) {
        if (passthrough == active) return;
        disconnect();
        passthrough = active;
    }
    private int lastError;
    private int accepted;

    GamepadBridge(Output out) { this.out = out; }

    final class Source implements VirtualGamepad.Listener {
        private final boolean[] buttons = new boolean[sentButtons.length];
        private final int[] axes = new int[sentAxes.length];

        @Override public void onButton(int button, boolean pressed) {
            if (passthrough) return;
            buttons[button] = pressed;
            boolean down = physical.buttons[button] || touch.buttons[button];
            if (sentButtons[button] != down && ok(out.button(ID, button, down))) {
                sentButtons[button] = down;
            }
        }

        @Override public void onAxis(int axis, int value) {
            if (passthrough) return;
            axes[axis] = value;
            int merged = touch.axes[axis] != 0 ? touch.axes[axis] : physical.axes[axis];
            if (sentAxes[axis] != merged && ok(out.axis(ID, axis, merged))) {
                sentAxes[axis] = merged;
            }
        }

        void release() {
            for (int i = 0; i < buttons.length; i++) onButton(i, false);
            for (int i = 0; i < axes.length; i++) onAxis(i, 0);
        }

        private void reset() {
            Arrays.fill(buttons, false);
            Arrays.fill(axes, 0);
        }
    }

    private boolean ok(int result) {
        lastError = result;
        if (result != 0) return false;
        attached = true;
        accepted++;
        return true;
    }

    String status() {
        if (passthrough) return "DualSense · USB passthrough";
        if (lastError != 0) return "Gamepad error " + lastError;
        return attached ? "Gamepad 1 · " + accepted + " updates" : "Gamepad · waiting for input";
    }

    void disconnect() {
        if (attached) out.unplug(ID);
        physical.reset();
        touch.reset();
        Arrays.fill(sentButtons, false);
        Arrays.fill(sentAxes, 0);
        accepted = lastError = 0;
        attached = false;
    }
}
