package com.example.parsecdemo;

import android.app.Instrumentation;
import android.content.Intent;
import android.opengl.*;
import android.os.*;
import android.view.Choreographer;
import android.util.Log;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.util.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;
import org.junit.Test;
import static org.junit.Assert.*;

/** Portal-only timing experiment. No user session or screen capture. */
public class DisplayTimingTest {
    final Instrumentation inst=InstrumentationRegistry.getInstrumentation();
    GLSurfaceView surface;
    boolean running;
    int delay;
    final Handler handler=new Handler(Looper.getMainLooper());
    final Runnable render=()->surface.requestRender();
    final Choreographer.FrameCallback callback=new Choreographer.FrameCallback() {
        public void doFrame(long time) {
            if (!running) return;
            if (delay==0) render.run();
            else handler.postAtTime(render,time/1000000+delay);
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    String shell(String cmd) throws Exception {
        try(InputStream stream=new ParcelFileDescriptor.AutoCloseInputStream(
                inst.getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
                        .executeShellCommand(cmd))) {
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] buf=new byte[2048];
            int n;
            while ((n=stream.read(buf))>0) out.write(buf,0,n);
            return out.toString("UTF-8");
        }
    }

    // Exercise both actual view implementations on a full-rate synthetic stream.
    @Test public void compareRenderers() throws Exception {
        ParsecActivity a=(ParsecActivity)inst.startActivitySync(new Intent(inst.getTargetContext(),
                ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        StreamWifi wifi=new StreamWifi();
        ClientGLSurface[] view=new ClientGLSurface[1];
        try {
            wifi.update(a,true);
            assertTrue(wifi.held());
            wifi.release();
            assertFalse(wifi.held());
            for (boolean experimental:new boolean[]{false,true}) {
                inst.runOnMainSync(()->{
                    ClientGLSurface v=view[0]=new ClientGLSurface(a);
                    v.setParsec(new StreamPlaybackTest.Feed() {
                        long last;
                        @Override public boolean clientGLRenderFrame() {
                            long now=System.nanoTime();
                            if (now-last<8_000_000) return false;
                            last=now;
                            SystemClock.sleep(2);
                            GLES20.glClearColor(.01f,.02f,.04f,1);
                            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
                            return true;
                        }
                    });
                    v.renderInit(experimental);
                    a.setContentView(v);
                });
                SystemClock.sleep(3150);
                String layer=null;
                for(String line:shell("dumpsys SurfaceFlinger --list").split("\n"))
                    if(line.startsWith("SurfaceView[com.psportal.openparsec.testbuild/") && line.contains("(BLAST)"))
                        layer=line;
                assertNotNull(layer);
                String stats=shell("dumpsys SurfaceFlinger --latency "+layer);
                List<Long> times=new ArrayList<>();
                long prev=0;
                int gaps=0;
                for(String row:stats.split("\n")) {
                    String[] cols=row.trim().split("\\s+");
                    if(cols.length!=3) continue;
                    long request=Long.parseLong(cols[0]), shown=Long.parseLong(cols[1]);
                    if (request==0 || shown<=request || shown==Long.MAX_VALUE) continue;
                    times.add(shown-request);
                    if(prev>0 && shown-prev>24500000L) gaps++;
                    prev=shown;
                }
                Collections.sort(times);
                int n=times.size();
                assertTrue(n>80);
                Log.i("PortalBench",view[0].timingSummary()+" n="+n+" median="+times.get(n/2)/1e6+
                        " p95="+times.get(n*95/100)/1e6+" gaps="+gaps);
                assertEquals(experimental?"EGL":"GL",view[0].rendererName());
                inst.runOnMainSync(()->view[0].shutdown());
                view[0]=null;
            }
        } finally {
            wifi.release();
            inst.runOnMainSync(()->{
                if (view[0]!=null) view[0].shutdown();
                a.finish();
            });
        }
    }

    @Test public void timing() throws Exception {
        ParsecActivity a=(ParsecActivity)inst.startActivitySync(new Intent(inst.getTargetContext(),
                ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.runOnMainSync(()->{
                surface=new GLSurfaceView(a);
                surface.setEGLContextClientVersion(2);
                surface.setRenderer(new GLSurfaceView.Renderer(){
                    public void onSurfaceCreated(GL10 gl,EGLConfig c) {
                        GLES20.glClearColor(.01f,.02f,.04f,1);
                    }
                    public void onSurfaceChanged(GL10 gl,int w,int h) {}
                    public void onDrawFrame(GL10 gl) {
                        SystemClock.sleep(2);
                        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
                    }
                });
                surface.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
                a.setContentView(surface);
            });
            SystemClock.sleep(400);
            String layer=null;
            for(String line:shell("dumpsys SurfaceFlinger --list").split("\n")) {
                if(line.startsWith("SurfaceView[com.psportal.openparsec.testbuild/") && line.contains("(BLAST)"))
                    layer=line;
            }
            assertNotNull(layer);
            for(int interval:new int[]{1,0}) for(int ms:new int[]{0,5,9,12}) {
                inst.runOnMainSync(()->{
                    delay=ms;
                    surface.queueEvent(()->EGL14.eglSwapInterval(EGL14.eglGetCurrentDisplay(), interval));
                    running=true;
                    Choreographer.getInstance().postFrameCallback(callback);
                });
                SystemClock.sleep(2600);
                String stats=shell("dumpsys SurfaceFlinger --latency "+layer);
                inst.runOnMainSync(()->{
                    running=false;
                    handler.removeCallbacks(render);
                    Choreographer.getInstance().removeFrameCallback(callback);
                });
                List<Long> times=new ArrayList<>();
                long prev=0;
                int gaps=0;
                for(String row:stats.split("\n")) {
                    String[] cols=row.trim().split("\\s+");
                    if(cols.length!=3)continue;
                    long request=Long.parseLong(cols[0]),shown=Long.parseLong(cols[1]);
                    if(request==0 || shown<=request || shown==Long.MAX_VALUE)continue;
                    times.add(shown-request);
                    if(prev>0 && shown-prev>24500000L)gaps++;
                    prev=shown;
                }
                Collections.sort(times);
                int n=times.size();
                assertTrue("rows="+n+" "+stats.substring(0, Math.min(120,stats.length())),n>80);
                Log.i("PortalBench","interval="+interval+" delay="+ms+" n="+n+" median="+times.get(n/2)/1e6+
                      " p95="+times.get(n*95/100)/1e6+" gaps="+gaps);
                SystemClock.sleep(100);
            }
        } finally {
            inst.runOnMainSync(()->{
                running=false;
                handler.removeCallbacks(render);
                Choreographer.getInstance().removeFrameCallback(callback);
                a.finish();
            });
        }
    }
}
