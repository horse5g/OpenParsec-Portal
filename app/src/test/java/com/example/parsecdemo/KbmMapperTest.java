package com.example.parsecdemo;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class KbmMapperTest implements KbmMapper.Output, GamepadBridge.Output {
    final List<String> events=new ArrayList<>();
    final int[] bindings=KbmMapper.DEFAULTS.clone();
    final KbmMapper map=new KbmMapper(bindings,this);
    final GamepadBridge pad=new GamepadBridge(this);
    int ticks;
    public void key(int c,boolean d){events.add("key "+c+" "+d);}
    public void click(int c,boolean d){events.add("mouse "+c+" "+d);}
    public void scroll(int t){events.add("scroll "+t);}
    public void move(int x,int y){events.add("move "+x+" "+y);}
    public void requestTick(){ticks++;}
    public int button(int id,int b,boolean d){events.add("pad "+b+" "+d);return 0;}
    public int axis(int id,int a,int v){events.add("axis");return 0;}
    public void unplug(int id){events.add("unplug");}

    @Test public void defaultLayoutAndRelease() {
        assertEquals(KbmMapper.CONTROLS.length,bindings.length);
        for(int code:bindings)assertTrue(KbmMapper.valid(code));
        pad.keyboard(map);
        pad.physical.onAxis(1,-32000);
        pad.physical.onAxis(0,30000);
        pad.physical.onAxis(5,8000);
        pad.physical.onAxis(5,5400);
        pad.physical.onButton(0,true);
        pad.physical.onButton(0,true);
        pad.touch.onButton(2,true);
        pad.physical.release();
        assertEquals(List.of("key 26 true","key 7 true","mouse 1 true","key 44 true",
                "key 44 false","mouse 1 false","key 7 false","key 26 false"),events);
    }

    @Test public void sharedMappingsAndScroll() {
        bindings[1]=bindings[0];
        bindings[2]=KbmMapper.WHEEL_DOWN;
        map.onButton(0,true);
        map.onButton(1,true);
        map.onButton(0,false);
        map.onButton(2,true);
        map.onButton(2,true);
        map.release();
        assertEquals(List.of("key 44 true","scroll -1","key 44 false"),events);
    }

    @Test public void stickMotionContinuesWithoutNewReportsAndStopsOnRelease() {
        map.onAxis(2,1800);
        assertEquals(0,ticks);
        map.onAxis(2,32767);
        map.tick(1_000_000_000L);
        map.tick(1_016_666_667L);
        assertEquals(2,events.size());
        assertTrue(events.get(0).startsWith("move 1"));
        map.release();
        map.tick(1_033_333_333L);
        assertEquals(2,events.size());
    }

    @Test public void disconnectIsExplicitAndKbmRemainsAvailable() {
        pad.physical.onButton(0,true);
        pad.keyboard(map);
        pad.physical.onButton(0,true);
        pad.setDetached(true);
        pad.setDetached(true);
        pad.physical.onButton(2,true);
        pad.keyboard(null);
        pad.physical.onButton(0,true);
        pad.touch.onAxis(1,1000);
        pad.setDetached(false);
        pad.physical.onButton(1,true);
        assertEquals(List.of("pad 0 true","pad 0 false","key 44 true","key 44 false",
                "unplug","key 21 true","key 21 false","pad 0 false","pad 1 true"),events);
    }

    @Test public void passthroughDoesNotBlockKbmOrSendStandardPad() {
        pad.passthrough(true);
        pad.keyboard(map);
        pad.physical.onAxis(4,32767);
        pad.setDetached(true);
        pad.setDetached(false);
        pad.keyboard(null);
        pad.physical.onButton(0,true);
        assertEquals(List.of("mouse 3 true","mouse 3 false"),events);
    }

    @Test public void helperNegotiatesControlFramesOnly() {
        byte[] status=new byte[23];
        assertEquals(0,DualSenseReports.attachment(status));
        status[1]='P';status[2]='A';status[3]='D';status[4]=2;
        assertEquals(2,DualSenseReports.attachment(status));
        assertNull(DualSenseReports.triggers(status));
        assertArrayEquals(Arrays.copyOf(status,64),DualSenseReports.control(2));
        status[0]=4;
        assertEquals(0,DualSenseReports.attachment(status));
    }

    @Test public void shortcutHoldsSharedModifiersAndReleasesInReverse() {
        bindings[0]=KbmMapper.combine(new int[]{41,224,225},3);
        bindings[1]=KbmMapper.combine(new int[]{224,301},2);
        assertTrue(KbmMapper.valid(bindings[0]));
        assertEquals("Ctrl + Shift + Esc",KbmMapper.name(bindings[0]));
        map.onButton(0,true);
        map.onButton(1,true);
        map.onButton(0,false);
        map.release();
        assertEquals(List.of("key 224 true","key 225 true","key 41 true","mouse 1 true",
                "key 41 false","key 225 false","mouse 1 false","key 224 false"),events);
    }

    @Test public void invalidCombosAreRejected() {
        assertFalse(KbmMapper.valid(512));
        assertFalse(KbmMapper.valid(-1));
        assertFalse(KbmMapper.valid(5 | (5<<9)));
        assertFalse(KbmMapper.valid(4 | (6<<18)));
        assertThrows(IllegalArgumentException.class,()->KbmMapper.combine(new int[]{5,308},2));
        assertThrows(IllegalArgumentException.class,()->KbmMapper.combine(new int[]{4,4},2));
    }

    @Test public void allFunctionKeysAndExtendedCombo() {
        for(int n=1;n<=24;n++) {
            int code=n<=12?57+n:91+n;
            assertTrue(KbmMapper.valid(code));
            assertEquals("F"+n,KbmMapper.name(code));
            bindings[0]=code;
            map.onButton(0,true);
            map.onButton(0,false);
            assertEquals(List.of("key "+code+" true","key "+code+" false"),events);
            events.clear();
        }
        bindings[0]=KbmMapper.combine(new int[]{224,115},2);
        map.onButton(0,true);
        map.release();
        assertEquals(List.of("key 224 true","key 115 true","key 115 false","key 224 false"),events);
    }
}
