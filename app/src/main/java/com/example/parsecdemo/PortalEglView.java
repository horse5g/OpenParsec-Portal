package com.example.parsecdemo;

import android.content.Context;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.util.Log;
import android.view.Choreographer;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import java.util.concurrent.CountDownLatch;
import static android.opengl.EGL14.*;

/** One GL thread owns the context, SDK rendering and all window transitions.
 * Keep the context while the Android window is being replaced. */
final class PortalEglView extends SurfaceView implements SurfaceHolder.Callback {
    interface Client {
        void resize(int w,int h);
        boolean draw(DisplayPacer timing);
        void releaseGraphics();
        void fallback(boolean safe);
    }

    private final Client client;
    private final HandlerThread thread=new HandlerThread("PortalEGL",Process.THREAD_PRIORITY_DISPLAY);
    private final Handler worker;
    private final Handler main=new Handler(android.os.Looper.getMainLooper());
    private final DisplayPacer timing=new DisplayPacer();
    private Choreographer clock;
    private EGLDisplay display=EGL_NO_DISPLAY;
    private EGLContext context=EGL_NO_CONTEXT;
    private EGLSurface window=EGL_NO_SURFACE;
    private EGLConfig config;
    private boolean active, paced=true, scheduled, force, used, failed;
    private volatile boolean closed;
    private long vsync;
    private volatile int phaseUs;
    private volatile long swaps;

    PortalEglView(Context c,Client client) {
        super(c);
        this.client=client;
        thread.start();
        worker=new Handler(thread.getLooper());
        getHolder().addCallback(this);
    }

    String summary() { return "EGL phaseUs="+phaseUs+" swaps="+swaps; }

    @Override public void surfaceCreated(SurfaceHolder holder) {}
    @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height) {
        Surface surface=holder.getSurface();
        float hz=getDisplay()==null ? 60 : getDisplay().getRefreshRate();
        worker.post(()->{
            if (closed || failed || !surface.isValid() || width<=0 || height<=0) return;
            try {
                if (window==EGL_NO_SURFACE) attach(surface);
                timing.refresh(hz);
                client.resize(width,height);
                force=true;
                schedule();
            } catch (RuntimeException e) { fail(); }
        });
    }
    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        sync(()->{
            cancel();
            detach();
        });
    }

    void runFrames(boolean enabled,boolean lowLatency) {
        worker.post(()->{
            active=enabled;
            paced=lowLatency;
            if (active) schedule();
            else cancel();
        });
    }

    // Finish work that references the current native client before teardown.
    void retire() {
        sync(()->{
            active=false;
            cancel();
            if (used && window!=EGL_NO_SURFACE) client.releaseGraphics();
            used=false;
            force=true;
        });
    }

    void close() {
        if (closed) return;
        getHolder().removeCallback(this);
        sync(()->{
            closed=true;
            cancel();
            detach();
            if (context!=EGL_NO_CONTEXT) eglDestroyContext(display,context);
            if (display!=EGL_NO_DISPLAY) eglTerminate(display);
            eglReleaseThread();
        });
        thread.quitSafely();
    }

    private void sync(Runnable action) {
        if (closed) return;
        CountDownLatch done=new CountDownLatch(1);
        if (!worker.post(()->{ try { action.run(); } finally { done.countDown(); } })) return;
        boolean interrupted=false;
        for (;;) {
            try { done.await(); break; }
            catch (InterruptedException e) { interrupted=true; }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    private void attach(Surface surface) {
        if (context==EGL_NO_CONTEXT) {
            display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
            if (display==EGL_NO_DISPLAY || !eglInitialize(display,null,0,null,0))
                throw new IllegalStateException();
            int[] attr={EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,EGL_SURFACE_TYPE,EGL_WINDOW_BIT,
                    EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,0,EGL_NONE};
            EGLConfig[] configs=new EGLConfig[1];
            int[] count=new int[1];
            if (!eglChooseConfig(display,attr,0,configs,0,1,count,0) || count[0]<1)
                throw new IllegalStateException();
            config=configs[0];
            context=eglCreateContext(display,config,EGL_NO_CONTEXT,
                    new int[]{EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE},0);
            if (context==EGL_NO_CONTEXT) throw new IllegalStateException();
        }
        window=eglCreateWindowSurface(display,config,surface,new int[]{EGL_NONE},0);
        if (window==EGL_NO_SURFACE || !eglMakeCurrent(display,window,window,context))
            throw new IllegalStateException();
        eglSwapInterval(display,1);
        clock=Choreographer.getInstance();
    }

    private void detach() {
        if (window==EGL_NO_SURFACE) return;
        eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
        eglDestroySurface(display,window);
        window=EGL_NO_SURFACE;
    }

    private void fail() {
        if (failed || closed) return;
        failed=true;
        int error=eglGetError();
        Log.w("PortalTiming","EGL fallback error "+error);
        cancel();
        boolean safe=!used || (error!=EGL_CONTEXT_LOST && context.equals(eglGetCurrentContext()));
        if (safe && used) client.releaseGraphics();
        used=false;
        detach();
        main.post(()->{if (!closed) client.fallback(safe);});
    }

    private final Choreographer.FrameCallback tick=this::onFrame;
    private final Runnable render=this::renderFrame;
    private void cancel() {
        if (clock!=null) clock.removeFrameCallback(tick);
        worker.removeCallbacks(render);
        scheduled=false;
    }
    private void schedule() {
        if (!active || failed || closed || scheduled || window==EGL_NO_SURFACE) return;
        scheduled=true;
        clock.postFrameCallback(tick);
    }
    private void onFrame(long frame) {
        vsync=frame;
        long delay=timing.offset(paced);
        phaseUs=(int)(delay/1000);
        worker.postAtTime(render,(frame+delay)/1_000_000);
    }
    private void renderFrame() {
        scheduled=false;
        if (!active || failed || closed || window==EGL_NO_SURFACE) return;
        long start=System.nanoTime();
        timing.begin(vsync,start);
        try {
            used=true;
            boolean fresh=client.draw(paced ? timing : null);
            if (fresh || force) {
                if (!eglSwapBuffers(display,window)) { fail(); return; }
                force=false;
                swaps++;
            }
            timing.finish(vsync,start,System.nanoTime(),fresh);
            schedule();
        } catch (RuntimeException e) { fail(); }
    }
}
