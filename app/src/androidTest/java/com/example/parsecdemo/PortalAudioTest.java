package com.example.parsecdemo;

import android.media.AudioManager;
import android.util.Log;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;

public class PortalAudioTest {
    @Test public void sessionAudioDelay() {
        assertTrue(PortalPlayback.delayProbe());
    }

    @Test public void directHeadphonesAndGain() {
        AudioManager am = InstrumentationRegistry.getInstrumentation().getTargetContext().getSystemService(AudioManager.class);
        int port=PortalPlayback.preferred(am);
        assertTrue("Attach headphones first",port>0);
        for (int level : new int[]{64,63,32,1,0}) {
            PortalPlayback.configure(port,level);
            int[] result=PortalPlayback.silentProbe(false);
            Log.i("PortalPlayback","test port="+result[0]+" frames="+result[1]+" step="+level+" scaled="+result[2]);
            assertEquals(port,result[0]);
            assertTrue(result[1]>0);
            assertArrayEquals(new int[]{7500,-7500,30000,-30000},
                    java.util.Arrays.copyOfRange(result,4,8));
            assertEquals(level==0?0:30000*Math.pow(10,(level-64)/20.0),result[2],1.6);
        }
    }

    @Test public void jitterAndMissingAudio() {
        AudioManager am=InstrumentationRegistry.getInstrumentation().getTargetContext().getSystemService(AudioManager.class);
        int port=PortalPlayback.preferred(am);
        assertTrue("Attach headphones first",port>0);
        PortalPlayback.configure(port,64);
        int[] r=PortalPlayback.gapProbe();
        Log.i("PortalPlayback","gap probe "+java.util.Arrays.toString(r));
        assertEquals("waveform continuity",1,r[8]);
        assertTrue("covered missing frames",r[2]>0);
        assertTrue("late samples bounded",r[3]<=r[1]+r[2]);
        assertEquals("underruns after warm-up",0,r[4]);
        assertTrue("lead grew beyond half a burst",r[6]<=r[5]+r[0]/2);
        assertTrue("playback stalled",r[7]>3.7*48000);
    }

    @Test public void sustainedAfterTimeoutAndRouteChanges() {
        AudioManager am=InstrumentationRegistry.getInstrumentation().getTargetContext().getSystemService(AudioManager.class);
        int port=PortalPlayback.preferred(am);
        assertTrue("Attach headphones first",port>0);
        PortalPlayback.configure(port,51);
        int[] result=PortalPlayback.silentProbe(true);
        Log.i("PortalPlayback","recovery port="+result[0]+" frames="+result[1]+" opens="+result[3]);
        assertEquals(port,result[0]);
        assertEquals(4,result[3]);
        assertEquals("drift underruns",0,result[8]);
        assertTrue("Expected >8s after last route change",result[1]>384000);
    }
}
