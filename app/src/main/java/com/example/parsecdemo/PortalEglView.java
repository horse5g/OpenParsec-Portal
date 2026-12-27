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
    static { System.loadLibrary("parsec-bindings"); }
    interface Client {
        void resize(int w,int h);
        boolean draw(DisplayPacer timing);
        void releaseGraphics();
        void fallback(boolean safe);
    }

    private final Client client;
    private final StreamTiming stats;
    private final boolean advanced;
    private final boolean portalQueue;
    private final long[] sample=new long[5];
    private long expected, deadline;
    private volatile boolean timed;
    private Timeline timeline;
    private static native boolean enableTiming();
    private static native int swapTimed(long expected,long period,long[] sample);

    // Keep API 33 symbols out of pre-33 callback signatures. FrameData is
    // valid only inside onVsync. Store scalar times on the owning thread.
    @androidx.annotation.RequiresApi(33)
    private final class Timeline implements Choreographer.VsyncCallback {
        @Override public void onVsync(Choreographer.FrameData data) {
            Choreographer.FrameTimeline preferred=data.getPreferredFrameTimeline();
            plan(data.getFrameTimeNanos(),preferred.getDeadlineNanos(),
                    preferred.getExpectedPresentationTimeNanos());
        }
        void post() { clock.postVsyncCallback(this); }
        void remove() { clock.removeVsyncCallback(this); }
    }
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
    private volatile boolean retiring;
    private long vsync;
    private volatile int phaseUs;
    private int interval=-1;
    private volatile long swaps, rearms;

    PortalEglView(Context c,StreamTiming stats,boolean advanced,Client client) {
        super(c);
        this.client=client;
        this.stats=stats;
        this.advanced=advanced;
        portalQueue=advanced && "bengal_515".equals(android.os.Build.DEVICE);
        thread.start();
        worker=new Handler(thread.getLooper());
        getHolder().addCallback(this);
    }

    boolean timingActive() { return timed; }
    String summary() { return "EGL timing="+timed+" phaseUs="+phaseUs+" swaps="+swaps
            +" advances="+timing.gapAdvances()+" rearms="+rearms; }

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
        Runnable removeWindow = () -> {
            cancel();
            detach();
        };
        // A retirement already queued on the GL thread prevents further
        // swaps. Do not wait on the same stalled draw again on the UI thread.
        if (retiring) worker.post(removeWindow);
        else sync(removeWindow);
    }

    void runFrames(boolean enabled,boolean lowLatency) {
        worker.post(()->{
            if (enabled && (!active || lowLatency!=paced)) {
                cancel();
                timing.reset();
                if (window!=EGL_NO_SURFACE) timed=advanced && lowLatency && enableTiming();
            }
            active=enabled;
            paced=lowLatency;
            if (active) schedule();
            else cancel();
        });
    }

    private void releaseClient() {
        active = false;
        cancel();
        if (used && window != EGL_NO_SURFACE) client.releaseGraphics();
        used = false;
        force = true;
    }

    void retire() { sync(this::releaseClient); }

    void retireAsync(Runnable finished) {
        retiring = true;
        worker.post(() -> {
            releaseClient();
            retiring = false;
            main.post(finished);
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

    // Debug instrumentation exercises real context teardown and creation
    // while the old context is still valid for the SDK's cleanup call.
    void recreateForTest() {
        if (!BuildConfig.DEBUG) throw new IllegalStateException();
        Surface surface=getHolder().getSurface();
        sync(()->{
            cancel();
            if (used) client.releaseGraphics();
            used=false;
            detach();
            eglDestroyContext(display,context);
            context=EGL_NO_CONTEXT;
            eglTerminate(display);
            display=EGL_NO_DISPLAY;
            attach(surface);
            force=true;
            schedule();
        });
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
        interval=-1;
        clock=Choreographer.getInstance();
        timing.reset();
        if (advanced && android.os.Build.VERSION.SDK_INT>=33) timeline=new Timeline();
        timed=advanced && active && paced && enableTiming();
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
        if (timeline!=null) timeline.remove();
        if (clock!=null) clock.removeFrameCallback(tick);
        worker.removeCallbacks(render);
        scheduled=false;
    }
    private void schedule() {
        if (!active || failed || closed || scheduled || window==EGL_NO_SURFACE) return;
        scheduled=true;
        if (timeline!=null && paced) timeline.post();
        else clock.postFrameCallback(tick);
    }
    private void onFrame(long frame) {
        plan(frame,0,0);
    }
    private void plan(long frame,long due,long target) {
        if (portalQueue && paced && timing.staleAfterStalls(frame)) {
            rearms++;
            scheduled=false;
            schedule();
            return;
        }
        vsync=frame;
        long p=timing.periodNs();
        boolean valid=due>frame && due-frame<=2*p && target>=due && target-frame<=3*p;
        deadline=valid ? due : 0;
        expected=valid ? target : 0;
        long delay=portalQueue && paced ? timing.schedulePortal(frame,deadline)
                : timing.schedule(frame,deadline,paced);
        phaseUs=(int)(delay/1000);
        worker.postAtTime(render,(frame+delay)/1_000_000);
    }
    private void renderFrame() {
        scheduled=false;
        if (!active || failed || closed || window==EGL_NO_SURFACE) return;
        long start=System.nanoTime();
        timing.begin(vsync,start);
        try {
            // Interval zero lets a burst overwrite a pending window buffer.
            // Keep the legacy mode available for comparison on the Portal.
            int target=paced && !advanced && "bengal_515".equals(android.os.Build.DEVICE)?0:1;
            if (interval!=target) {
                if (!eglSwapInterval(display,target)) Log.w("PortalTiming","Default EGL pacing retained");
                interval=target;
            }
            // Arm the next vsync before the SDK draw and swap. The same
            // looper serializes callbacks, so draws cannot overlap.
            schedule();
            used=true;
            boolean fresh=client.draw(paced ? timing : null);
            if (retiring) return;
            if (fresh || force) {
                if (portalQueue && paced) android.opengl.GLES20.glFlush();
                if (deadline!=0 && stats.enabled()) stats.submitted(System.nanoTime()>=deadline);
                if (timed && paced) {
                    int result=swapTimed(expected,timing.periodNs(),sample);
                    if (result<0) { fail(); return; }
                    if (result==2) timed=false;
                    if (result==1) {
                        if (portalQueue) timing.portalPresentation(sample[1]-sample[0]);
                        else timing.feedback(sample[1],sample[2]);
                        if (stats.enabled()) stats.presented(sample[0],sample[1],sample[2],timing.periodNs(),sample[3],sample[4]);
                    }
                } else if (!eglSwapBuffers(display,window)) { fail(); return; }
                force=false;
                swaps++;
            } else if (portalQueue && paced) {
                // A timeout redraws the previous image into the back buffer.
                // Send that work to the GPU now, without waiting or swapping,
                // so the next fresh frame doesn't inherit deferred draws.
                android.opengl.GLES20.glFlush();
            }
            long finish=System.nanoTime();
            if (portalQueue && paced && fresh) timing.portalSubmission(finish-start,finish);
            timing.finish(vsync,start,finish,fresh);
        } catch (RuntimeException e) { fail(); }
    }
}
