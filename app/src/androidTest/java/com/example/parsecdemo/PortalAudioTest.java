package com.example.parsecdemo;

import android.media.AudioManager;
import android.util.Log;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;

public class PortalAudioTest {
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
            assertEquals(level==0?0:30000*Math.pow(10,(level-64)/20.0),result[2],1.6);
        }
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
        assertTrue("Expected >8s after last route change",result[1]>384000);
    }
}
