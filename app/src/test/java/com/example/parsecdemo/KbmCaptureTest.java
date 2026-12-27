package com.example.parsecdemo;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.example.parsecdemo.KbmCapture.*;

public class KbmCaptureTest {
    private final KbmCapture c=new KbmCapture();

    @Test public void keyAndReleaseBelongToOneGesture() {
        for(int i=0;i<=16;i++) {
            c.listen(true);
            assertEquals(i,c.key(i,true,false));
            assertFalse(c.listening());
            assertEquals(CONSUME,c.key(i,true,true));
            assertEquals(CONSUME,c.key(i,false,false));
            assertEquals(PASS,c.key(i,true,false));
            assertEquals(PASS,c.key(i,false,false));
        }
        c.listen(true);
        assertEquals(PASS,c.key(-1,true,false));
        assertEquals(CONSUME,c.key(1,true,true));
        assertTrue(c.listening());
    }

    @Test public void strongestDirectionAndNeutralRearm() {
        assertEquals(CONSUME,c.motion(0,0,.02f,.02f,-.15f,.05f,0,0));
        assertTrue(c.listening());
        assertEquals(23,c.motion(0,0,0,0,0,.7f,.8f,-.95f));
        c.listen(true);
        assertEquals(CONSUME,c.motion(0,0,0,0,0,0,.85f,0));
        assertEquals(CONSUME,c.motion(0,0,0,0,0,0,0,0));
        assertEquals(18,c.motion(0,0,0,0,.8f,0,0,0));
    }

    @Test public void hatTriggersAndAllStickDirections() {
        int[] slots={13,14,11,12,15,16,17,18,19,20,21,22,23,24};
        int[] axes={0,0,1,1,2,3,4,4,5,5,6,6,7,7};
        for(int i=0;i<slots.length;i++) {
            c.listen(true);
            c.motion(0,0,0,0,0,0,0,0);
            float[] a=new float[8];
            a[axes[i]]=i==4 || i%2==1 ? 1 : -1;
            assertEquals(slots[i],c.motion(a[0],a[1],a[2],a[3],a[4],a[5],a[6],a[7]));
        }
    }

    @Test public void ignoreDuplicateDigitalAndAxisReportsInEitherOrder() {
        assertEquals(15,c.key(15,true,false));
        c.listen(true);
        assertEquals(CONSUME,c.motion(0,0,.9f,0,0,0,0,0));
        assertEquals(CONSUME,c.key(15,false,false));
        assertTrue(c.listening());
        assertEquals(CONSUME,c.motion(0,0,0,0,0,0,0,0));
        assertEquals(12,c.motion(0,1,0,0,0,0,0,0));
        assertEquals(CONSUME,c.key(12,true,false));
        assertEquals(CONSUME,c.key(12,false,false));
        assertEquals(CONSUME,c.motion(0,0,0,0,0,0,0,0));
        assertEquals(PASS,c.motion(0,1,0,0,0,0,0,0));
    }
}
