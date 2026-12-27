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
            for (int mode=0;mode<3;mode++) {
                boolean experimental=mode!=0;
                boolean advanced=mode==2;
                long cpu=android.os.Process.getElapsedCpuTime();
                long start=SystemClock.uptimeMillis();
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
                    v.stats.enable(true);
                    v.renderInit(experimental,advanced);
                    a.setContentView(v);
                });
                SystemClock.sleep(3150);
                long elapsed=SystemClock.uptimeMillis()-start;
                long cpuMs=android.os.Process.getElapsedCpuTime()-cpu;
                long pss=Debug.getPss();
                String layer=null;
                for(String line:shell("dumpsys SurfaceFlinger --list").split("\n"))
                    if(line.startsWith("SurfaceView[com.psportal.openparsec.testbuild/") && line.contains("(BLAST)"))
                        layer=line;
                assertNotNull(layer);
                String stats=shell("dumpsys SurfaceFlinger --latency "+layer);
                List<Long> times=new ArrayList<>();
                long prev=0;
                int gaps=0;
                long previousRequest=0;
                for(String row:stats.split("\n")) {
                    String[] cols=row.trim().split("\\s+");
                    if(cols.length!=3) continue;
                    long request=Long.parseLong(cols[0]), shown=Long.parseLong(cols[1]);
                    if (shown<=0 || shown==Long.MAX_VALUE) continue;
                    assertTrue("Request timestamp missing, stale or future at "+times.size(),
                            request>previousRequest && request<shown);
                    previousRequest=request;
                    times.add(shown-request);
                    if(prev>0 && shown-prev>24500000L) gaps++;
                    prev=shown;
                }
                Collections.sort(times);
                int n=times.size();
                assertTrue(n>80);
                Log.i("PortalBench","advanced="+advanced+" "+view[0].timingSummary()+
                        " n="+n+" median="+times.get((n-1)/2)/1e6+
                        " p95="+times.get((n*95-1)/100)/1e6+" p99="+times.get((n*99-1)/100)/1e6+
                        " gaps="+gaps+" cpuMs="+cpuMs+" elapsedMs="+elapsed+" pssKiB="+pss+
                        " "+view[0].stats.detail().replace('\n',' '));
                if (advanced && "bengal_515".equals(Build.DEVICE))
                    assertTrue("Native timing inactive",((PortalEglView)view[0].getChildAt(0)).timingActive());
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
                      " p95="+times.get((n*95-1)/100)/1e6+" p99="+times.get((n*99-1)/100)/1e6+" gaps="+gaps);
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

    // One continuous surface per pass. A repeat still draws, just as
    // ParsecClientGLRenderFrame does on a zero-timeout miss.
    static final class QueueFeed implements PortalEglView.Client {
        final java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);
        int tick, submitted, program;
        long first, last, burst;
        int texture, color;
        final java.nio.FloatBuffer xy=java.nio.ByteBuffer.allocateDirect(32)
                .order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer()
                .put(new float[]{-1,-1,1,-1,-1,1,1,1});
        final boolean interruptedBurst;
        QueueFeed(boolean interruptedBurst) {
            this.interruptedBurst=interruptedBurst;
            xy.rewind();
        }
        void shader(int type,String source) {
            int s=GLES20.glCreateShader(type);
            GLES20.glShaderSource(s,source);
            GLES20.glCompileShader(s);
            GLES20.glAttachShader(program,s);
            GLES20.glDeleteShader(s);
        }
        public void resize(int width,int height) {
            GLES20.glViewport(0,0,width,height);
            if (program!=0) return;
            program=GLES20.glCreateProgram();
            shader(GLES20.GL_VERTEX_SHADER,"attribute vec2 xy; varying vec2 uv; void main(){uv=xy*0.5+0.5;gl_Position=vec4(xy,0.,1.);}");
            shader(GLES20.GL_FRAGMENT_SHADER,"precision mediump float; uniform sampler2D tex; uniform float shift; varying vec2 uv; void main(){gl_FragColor=vec4(.02,.03,.04,1.)+texture2D(tex,uv)+vec4(.05,.08,.1,0.)*step(abs(uv.x-shift),.025);}");
            GLES20.glBindAttribLocation(program,0,"xy");
            GLES20.glLinkProgram(program);
            int[] linked=new int[1];
            GLES20.glGetProgramiv(program,GLES20.GL_LINK_STATUS,linked,0);
            if (linked[0]==0) throw new IllegalStateException("Benchmark shader failed");
            GLES20.glUseProgram(program);
            color=GLES20.glGetUniformLocation(program,"shift");
            GLES20.glEnableVertexAttribArray(0);
            GLES20.glVertexAttribPointer(0,2,GLES20.GL_FLOAT,false,0,xy);
            int[] textures=new int[1];
            GLES20.glGenTextures(1,textures,0);
            texture=textures[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,texture);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D,0,GLES20.GL_RGBA,1920,1080,0,
                    GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,java.nio.ByteBuffer.allocateDirect(1920*1080*4));
            if (GLES20.glGetError()!=GLES20.GL_NO_ERROR)
                throw new IllegalStateException("Benchmark texture failed");
        }
        public boolean draw(DisplayPacer timing) {
            if (tick>=(interruptedBurst?120:151)) { done.countDown(); return false; }
            // Ten single-frame holes in two seconds of 55 FPS motion. Model
            // extra work on the returning frame with a longer draw.
            boolean fresh=interruptedBurst ? tick%12!=10 : tick>=90 || tick%5==0 || tick%5==2;
            if (fresh) {
                SystemClock.sleep(interruptedBurst ? (tick%12==11?8:3) : (tick%13==4?6:4));
                GLES20.glUniform1f(color,(submitted%60)/60f);
            }
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);
            long now=System.nanoTime();
            if (tick==0) first=now;
            if (tick==(interruptedBurst?11:90)) burst=now;
            if (fresh) { last=now; submitted++; }
            tick++;
            return fresh;
        }
        public void releaseGraphics() {
            GLES20.glDeleteProgram(program);
            GLES20.glDeleteTextures(1,new int[]{texture},0);
        }
        public void fallback(boolean safe) { done.countDown(); }
    }

    @Test public void variableRateQueue() throws Exception { checkQueue(false); }

    @Test public void interruptedBurstQueue() throws Exception { checkQueue(true); }

    private void checkQueue(boolean interruptedBurst) throws Exception {
        ParsecActivity a=(ParsecActivity)inst.startActivitySync(new Intent(inst.getTargetContext(),
                ParsecActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        PortalEglView[] view=new PortalEglView[1];
        try {
            for (int pass=0;pass<3;pass++) {
                QueueFeed feed=new QueueFeed(interruptedBurst);
                StreamTiming m=new StreamTiming();
                m.enable(true);
                inst.runOnMainSync(()->{
                    PortalEglView v=view[0]=new PortalEglView(a,m,true,feed);
                    a.setContentView(v);
                    v.runFrames(true,true);
                });
                assertTrue(feed.done.await(7,java.util.concurrent.TimeUnit.SECONDS));
                view[0].runFrames(false,true);
                SystemClock.sleep(180);
                String layer=null;
                for(String line:shell("dumpsys SurfaceFlinger --list").split("\n"))
                    if(line.startsWith("SurfaceView[com.psportal.openparsec.testbuild/") && line.contains("(BLAST)"))
                        layer=line;
                assertNotNull(layer);
                List<Long> all=new ArrayList<>(), sparse=new ArrayList<>(), fast=new ArrayList<>();
                long prev=0, previousRequest=0;
                int gaps=0, extra=0, longest=0, run=0;
                for(String row:shell("dumpsys SurfaceFlinger --latency "+layer).split("\n")) {
                    String[] cols=row.trim().split("\\s+");
                    if(cols.length!=3) continue;
                    long q=Long.parseLong(cols[0]), shown=Long.parseLong(cols[1]);
                    if(shown<=0 || shown==Long.MAX_VALUE || q<feed.first) continue;
                    assertTrue("Unexpected presentation row "+row,q<shown && q>previousRequest);
                    previousRequest=q;
                    if(q>=feed.burst) {
                        assertTrue("Repeated presentation",shown>prev);
                        if(!fast.isEmpty() && shown-prev>24500000L) gaps++;
                        if(shown-q>30_000_000L) {
                            extra++;
                            longest=Math.max(longest,++run);
                        } else run=0;
                        fast.add(shown-q);
                    } else sparse.add(shown-q);
                    prev=shown;
                    all.add(shown-q);
                }
                for(List<Long> list:Arrays.asList(all,sparse,fast)) Collections.sort(list);
                assertFalse(sparse.isEmpty());
                assertFalse(fast.isEmpty());
                Log.i("PortalBench",(interruptedBurst?"interrupted":"mixed")+" pass="+pass+
                        " extra="+extra+" longest="+longest+" n="+all.size()+"/"+feed.submitted+
                        " slow="+sparse.size()+" fast="+fast.size()+" gaps="+gaps+
                        " duration="+(feed.last-feed.burst)/1e6+" mid="+all.get(all.size()/2)/1e6+
                        " sparse="+sparse.get(sparse.size()/2)/1e6+" fast="+fast.get(fast.size()/2)/1e6+
                        " p95="+all.get((all.size()*95-1)/100)/1e6+" "+view[0].summary()+
                        " "+m.detail().replace('\n',' '));
                assertEquals(interruptedBurst?110:97,feed.submitted);
                assertEquals("Missing presentations",feed.submitted,all.size());
                assertEquals(interruptedBurst?100:61,fast.size());
                assertTrue("Burst stalled",feed.last-feed.burst<(interruptedBurst?1_900_000_000L:1_100_000_000L));
                inst.runOnMainSync(()->view[0].close());
                view[0]=null;
            }
        } finally {
            inst.runOnMainSync(()->{
                if (view[0]!=null) view[0].close();
                a.finish();
            });
        }
    }
}
