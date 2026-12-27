package com.example.parsecdemo;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Arrays;
import static parsec.bindings.Parsec.*;

public class GamepadBridgeTest implements GamepadBridge.Output {
    private final List<String> events = new ArrayList<>();
    private final GamepadBridge bridge = new GamepadBridge(this);
    private int result;

    public int button(int id, int button, boolean pressed) {
        events.add(id + "b" + button + "=" + pressed);
        return result;
    }
    public int axis(int id, int axis, int value) {
        events.add(id + "a" + axis + "=" + value);
        return result;
    }
    public void unplug(int id) { events.add("unplug" + id); }

    @Test public void touchAndPadShareOneButtonWithoutLosingHolds() {
        bridge.physical.onButton(GAMEPAD_BUTTON_A, true);
        bridge.touch.onButton(GAMEPAD_BUTTON_A, true);
        bridge.touch.release();
        bridge.physical.onButton(GAMEPAD_BUTTON_A, false);
        assertEquals(Arrays.asList("1b0=true", "1b0=false"), events);
    }

    @Test public void physicalReleaseKeepsTouchControls() {
        bridge.touch.onButton(GAMEPAD_BUTTON_Y, true);
        bridge.physical.onAxis(GAMEPAD_AXIS_TRIGGERL, 30000);
        bridge.physical.release();
        bridge.touch.release();
        assertEquals(Arrays.asList("1b3=true","1a4=30000","1a4=0","1b3=false"),events);
    }

    @Test public void idleAxesDoNotCancelTouchAndPhysicalResumes() {
        bridge.touch.onAxis(GAMEPAD_AXIS_RX, 10000);
        bridge.physical.onAxis(GAMEPAD_AXIS_RX, 0);
        bridge.physical.onAxis(GAMEPAD_AXIS_RX, -12000);
        bridge.touch.release();
        bridge.physical.release();
        assertEquals(Arrays.asList("1a2=10000","1a2=-12000","1a2=0"),events);
    }

    @Test public void reconnectResetsButtonsAndUnplugsOnlyOnce() {
        bridge.physical.onButton(GAMEPAD_BUTTON_DPAD_LEFT, true);
        bridge.disconnect();
        bridge.disconnect();
        bridge.physical.onButton(GAMEPAD_BUTTON_DPAD_LEFT, true);
        assertEquals(Arrays.asList("1b13=true","unplug1","1b13=true"),events);
    }

    @Test public void rejectedUpdateIsNotCachedAsSent() {
        result=-12;
        bridge.physical.onButton(GAMEPAD_BUTTON_A,true);
        assertTrue(bridge.status().contains("-12"));
        result=0;
        bridge.physical.onButton(GAMEPAD_BUTTON_A,true);
        assertEquals(2,events.size());
    }

    @Test public void passthroughUnplugsAndSuppressesBothSourcesUntilLinkLost() {
        bridge.physical.onButton(0, true);
        bridge.passthrough(true);
        bridge.physical.onButton(1, true);
        bridge.touch.onAxis(0, 1000);
        bridge.passthrough(false);
        bridge.physical.onButton(0, true);
        assertEquals(Arrays.asList("1b0=true","unplug1","1b0=true"), events);
    }

    @Test public void triggerFeedbackIsIsolatedAndCanReleaseEitherSide() {
        byte[] msg = new byte[23];
        Arrays.fill(msg, (byte) 0x77);
        msg[0] = 8;
        msg[12] = 0x21;
        byte[] left = DualSenseReports.triggers(msg);
        assertEquals(48, left.length);
        for (int i=0; i<48; i++) {
            int expected = i==0 ? 2 : i==1 ? 8 : i>=22 && i<33 ? msg[i-10] : 0;
            assertEquals(expected, left[i]);
        }
        msg[0] = 12;
        msg[1] = 0x05;
        msg[12] = 0x05;
        Arrays.fill(msg, 2,12,(byte)0);
        Arrays.fill(msg, 13,23,(byte)0);
        assertArrayEquals(DualSenseReports.off(), DualSenseReports.triggers(msg));
        msg[1] = (byte)255;
        assertEquals(5, DualSenseReports.triggers(msg)[11]);
        msg[0] = 13;
        assertNull(DualSenseReports.triggers(msg));
        assertNull(DualSenseReports.triggers(new byte[22]));
    }

    @Test public void overlayReportsReleaseAllControls() {
        byte[] data=DualSenseReports.neutral();
        assertEquals(64,data.length);
        assertEquals(1,data[0]);
        for(int i=1;i<=4;i++) assertEquals(128,data[i]&255);
        assertEquals(8,data[8]);
        assertEquals(128,data[33]&255);
        assertEquals(128,data[37]&255);
        for (int i : new int[]{5,6,9,10,11}) assertEquals(0,data[i]);
    }

    @Test public void overlayHoldsConnectionWithoutLeakingInput() throws Exception {
        DualSenseReports.Input stream=new DualSenseReports.Input(0);
        byte[] pad=DualSenseReports.neutral();
        pad[8]=0x28;
        pad[6]=(byte)255;
        assertSame(pad,stream.next(0,false,pad,64));
        for (int t=1;t<10000;t+=100) {
            byte[] neutral=stream.next(t,true,pad,64);
            assertEquals(8,neutral[8]);
            assertEquals(0,neutral[6]);
            assertTrue(stream.holding);
            assertNull(stream.next(t+1,true,pad,64));
        }
        assertSame(pad,stream.next(10001,false,pad,64));
        assertFalse(stream.holding);
    }

    @Test public void longHardwareLossStaysNeutralAndRecovers() throws Exception {
        DualSenseReports.Input stream=new DualSenseReports.Input(0);
        byte[] pad=DualSenseReports.neutral();
        assertNull(stream.next(90,false,pad,0));
        assertNotNull(stream.next(100,false,pad,0));
        assertNotNull(stream.next(700,false,pad,0));
        assertTrue(stream.holding);
        assertSame(pad,stream.next(701,false,pad,64));
        assertFalse(stream.holding);
        assertNotNull(stream.next(3701,false,pad,0));
        assertArrayEquals(Arrays.copyOfRange(pad,8,64),Arrays.copyOfRange(stream.next(65000,false,pad,0),8,64));
        assertSame(pad,stream.next(65001,false,pad,64));
    }

    @Test public void micPressIsLocalAndOnlyFiresOncePerHold() {
        DualSenseReports.Mic mic=new DualSenseReports.Mic();
        byte[] input=DualSenseReports.neutral();
        input[10]=7;
        assertTrue(mic.consume(input,64));
        assertEquals(3,input[10]);
        input[10]=7;
        assertFalse(mic.consume(input,64));
        assertEquals(3,input[10]);
        assertFalse(mic.consume(input,64));
        input[10]=4;
        assertTrue(mic.consume(input,64));
    }

    @Test public void stickCenterAndEnds() {
        assertEquals(0,GamepadInputHandler.scale(.04f,0));
        assertEquals(0,GamepadInputHandler.scale(-.06f,.1f));
        assertEquals(32767,GamepadInputHandler.scale(1,0));
        assertEquals(-32767,GamepadInputHandler.scale(-1,0));
    }

    @Test public void sessionPadNeutralizesWithoutHotplug() {
        bridge.ensureAttached();
        bridge.physical.onButton(0,true);
        bridge.ensureAttached();
        bridge.neutral();
        bridge.touch.onAxis(3,500);
        bridge.neutral();
        bridge.ensureAttached();
        bridge.setDetached(true);
        bridge.ensureAttached();
        bridge.disconnect();
        assertEquals(List.of("1b0=false","1b0=true","1b0=false","1a3=500","1a3=0","unplug1"),events);
    }
}
