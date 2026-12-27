package com.example.parsecdemo;

import android.content.Context;
import android.opengl.GLSurfaceView;
import android.opengl.EGL14;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;

import javax.microedition.khronos.opengles.GL10;

import parsec.bindings.Parsec;

/**
 * Stream surface wrapper that:
 *  - renders Parsec stream
 *  - exposes Touchpad and Direct input modes (OpenParsec-equivalent)
 *  - reports a local visual cursor position to a TrackpadListener for an
 *    Android overlay view that traverses the entire visible viewport
 *  - maps client coordinates to host coordinates with the OpenParsec
 *    aspect-ratio (letterbox) math so the host cursor can reach the
 *    edges of the rendered frame even when aspects mismatch
 */
public class ClientGLSurface extends android.widget.FrameLayout {
    public interface TrackpadListener {
        void onTrackpadCursorChanged(float x, float y, boolean visible);
    }

    private Parsec parsec;
    private GLSurfaceView standard;
    private PortalEglView experimental;
    private volatile long skipped, probes, capped;
    // Single render-thread writer. Read cumulative counts off-thread so
    // diagnostics never wait on the SDK lock or allocate during a draw.
    private volatile long drawTicks, sdkCalls, freshResults, slowDraws, drawNs;

    String rendererName() { return experimental==null ? "GL" : "EGL"; }
    String timingSummary() {
        return (experimental==null ? "GL" : experimental.summary())+" skipped="+skipped+
                " probes="+probes+" capped="+capped+" ticks="+drawTicks+" calls="+sdkCalls+
                " fresh="+freshResults+" slow="+slowDraws+" drawUs="+drawNs/1000;
    }
    private final StreamAudioPump events=new StreamAudioPump("StreamEvents",10,()->{});
    private final java.util.concurrent.atomic.AtomicBoolean feedbackQueued=
            new java.util.concurrent.atomic.AtomicBoolean();
    private final Runnable feedback=()->{
        feedbackQueued.set(false);
        if (this.parsecAlive && !this.paused && getContext() instanceof ParsecActivity activity)
            activity.consumeRumble();
    };
    private final StreamAudioPump audioPump = new StreamAudioPump(() -> {
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
        } catch (SecurityException ignored) { /* Keep the regular Java priority. */ }
    });
    final StreamTiming stats=new StreamTiming();
    private volatile long displayPeriod=16_666_667L;
    void recoverVideo() { pacer.recover(); }
    long skippedFrames() { return skipped; }

    private final VideoPacer pacer = new VideoPacer();
    private volatile boolean lowLatency = true;
    private boolean initialized, paused, ticking, retiring;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private final android.view.Choreographer clock = android.view.Choreographer.getInstance();
    private final android.view.Choreographer.FrameCallback tick = new android.view.Choreographer.FrameCallback() {
        @Override public void doFrame(long timeNanos) {
            if (!ticking) return;
            // GLSurfaceView coalesces requests if the GPU is still busy.
            if (standard!=null) standard.requestRender();
            clock.postFrameCallback(this);
        }
    };

    public void setLowLatency(boolean enabled) {
        lowLatency = enabled;
        syncPacing();
    }

    public long peakGapMs() { return pacer.peakGapMs(); }

    private void syncPacing() {
        if (!initialized) return;
        boolean active = !paused && parsecAlive;
        if (active) {
            Parsec owner=parsec;
            audioPump.start(owner::clientPollAudio);
            events.start(()->{
                owner.clientPollEvents();
                if (owner.clientRumblePending() && feedbackQueued.compareAndSet(false,true))
                    post(feedback);
            });
        } else if (!retiring) stopReaders();
        if (experimental!=null) experimental.runFrames(active,lowLatency);
        if (standard!=null) standard.setRenderMode(active && !lowLatency ?
                GLSurfaceView.RENDERMODE_CONTINUOUSLY : GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        boolean needed = standard!=null && active && lowLatency;
        if (needed == ticking) return;
        ticking = needed;
        if (needed) clock.postFrameCallback(tick);
        else clock.removeFrameCallback(tick);
    }

    public void onPause() {
        cancelTouchInput();
        paused = true;
        syncPacing();
        if (standard!=null && !retiring) standard.onPause();
    }

    public void onResume() {
        if (standard!=null && !retiring) standard.onResume();
        if (paused) { recoverVideo(); stats.reset(); }
        paused = false;
        syncPacing();
    }

    // Input runs on the UI thread and must never queue behind GL. Lifecycle
    // changes take both locks after stopping the independent SDK readers.
    private final Object inputLock = new Object();
    private final Object parsecLock = new Object();
    private volatile boolean parsecAlive = false;

    private volatile int surfaceWidth = 0;
    private volatile int surfaceHeight = 0;

    private boolean trackpadMode = true;
    private float sensitivity = 1.6f;
    /** Set by external mouse-button row: when any virtual mouse button is held,
     *  the trackpad surface should NOT generate tap-clicks (we're in drag mode). */
    private volatile boolean externalButtonHeld = false;
    /** When middle-button scroll mode is active, vertical finger movement on the
     *  trackpad is translated into mouse wheel events instead of cursor motion. */
    private volatile boolean scrollMode = false;
    private float scrollAccum = 0f;
    /** Pixels of centroid drift per emitted wheel tick. Smaller = snappier
     *  scrolling. 8px feels close to a Mac/Windows precision touchpad — a
     *  100px finger swipe produces ~12 wheel ticks, which on Windows with
     *  the default 3-lines-per-tick setting is ~36 lines of scroll. */
    private static final float SCROLL_PX_PER_TICK = 8f;
    /** Base multiplier applied to each emitted wheel tick. The Parsec SDK
     *  wheel delta is a small integer; sending 2 per tick gives noticeably
     *  stronger scroll without overflowing the field or causing page-warps.
     *  The user-controllable {@link #scrollSensitivity} scales on top of this. */
    private static final int WHEEL_TICK_BASE = 2;
    /** User-configurable scroll sensitivity multiplier (Settings → Interactivity).
     *  1.0 = default, < 1.0 = slower, > 1.0 = faster. */
    private volatile float scrollSensitivity = 1.0f;
    private float cursorX = 0f;
    private float cursorY = 0f;
    private float lastX = 0f;
    private float lastY = 0f;
    private float downX = 0f;
    private float downY = 0f;
    private long downTime = 0L;
    private static final float TAP_SLOP_PX = 12f;
    private static final long TAP_MAX_MS = 180L;

    // ----- Multi-touch scroll state (used in both direct & trackpad modes) -----
    /** Engaged when a second finger touches down during a gesture. While true,
     *  finger motion translates to wheel events instead of cursor motion. */
    private boolean twoFingerScroll = false;
    private float twoFingerLastCentroidY = 0f;
    private float twoFingerLastCentroidX = 0f;
    private float twoFingerScrollAccum = 0f;
    private float twoFingerScrollAccumX = 0f;
    /** Tracks whether a two-finger gesture actually scrolled (moved enough to
     *  cross a scroll-tick threshold). Used to distinguish a two-finger TAP
     *  (right click on Win/Mac touchpads) from a two-finger drag. */
    private boolean twoFingerScrollFired = false;
    /** Cursor position at the moment ACTION_DOWN fired. When a second finger
     *  lands shortly after, we restore the cursor to this value so the brief
     *  one-finger drift before the multi-touch gesture engaged doesn't move
     *  the host mouse. */
    private float gestureStartCursorX = 0f, gestureStartCursorY = 0f;
    private long twoFingerDownTime = 0L;
    private float twoFingerDownCentroidX = 0f;
    private float twoFingerDownCentroidY = 0f;
    private static final long TWO_FINGER_TAP_MAX_MS = 220L;
    private static final float TWO_FINGER_TAP_SLOP_PX = 24f;

    // ----- Tap-tap-hold drag (trackpad mode) -----
    /** Time of the most recent ACTION_UP that completed a quick tap. A second
     *  ACTION_DOWN within {@link #TAP_TAP_HOLD_WINDOW_MS} of this time engages
     *  click-and-drag: the left button is held while that finger moves, and
     *  released on its lift. Standard trackpad behavior. */
    private long lastTapUpMs = 0L;
    private float lastTapUpX = 0f, lastTapUpY = 0f;
    private boolean tapTapHoldDragActive = false;
    private static final long TAP_TAP_HOLD_WINDOW_MS = 280L;
    private static final float TAP_TAP_HOLD_SLOP_PX = 32f;

    /** Left button is currently held by direct-touch mode (1-finger drag). */
    private boolean directLeftHeld = false;
    /** Direct-mode click is deferred briefly so a quick second finger can
     *  cancel it (preventing a stray click+drag at the start of a 2-finger
     *  scroll). Null when no pending click. */
    private Runnable directPendingClick = null;
    private static final long DIRECT_CLICK_DEFER_MS = 60L;

    // ----- Pinch zoom + pan (RustDesk-style, opt-in) -----
    /** Gating flag. When OFF (default), pinch / two-finger gestures pass
     *  through to the regular trackpad-style touch handler so the host
     *  sees them as normal scroll/touch input — no view-level zoom. When
     *  ON, two fingers zoom + pan the local GL surface. Toggled from the
     *  in-session FAB menu. */
    private volatile boolean zoomEnabled = false;
    private ScaleGestureDetector scaleDetector;
    private float zoom = 1.0f;
    private float panX = 0f, panY = 0f;
    private static final float MIN_ZOOM = 1.0f;
    private static final float MAX_ZOOM = 5.0f;
    /** Triggered when the user is actively pinching. Suppresses cursor /
     *  scroll handling so the pinch doesn't double-fire as e.g. a wheel
     *  event. */
    private boolean pinching = false;
    /** True for the duration of a 2-finger gesture once we've decided it's
     *  a PAN (not a scroll). Switching mid-gesture would feel jittery, so
     *  the decision sticks until all fingers lift. */
    private boolean panning = false;

    private int hostWidth = 1920;
    private int hostHeight = 1080;

    private TrackpadListener trackpadListener;

    public ClientGLSurface(Context context) {
        super(context);
        scaleDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScaleBegin(ScaleGestureDetector d) {
                        pinching = true;
                        return true;
                    }
                    @Override public boolean onScale(ScaleGestureDetector d) {
                        float prevZoom = zoom;
                        float newZoom = clamp(zoom * d.getScaleFactor(), MIN_ZOOM, MAX_ZOOM);
                        if (newZoom == prevZoom) return true;
                        // Zoom around the gesture focal point so the pixel
                        // under the user's fingers stays put.
                        float fx = d.getFocusX();
                        float fy = d.getFocusY();
                        float ratio = newZoom / prevZoom;
                        // Solve: new_pan + fx * new_zoom = old_pan + fx * old_zoom
                        // (we want the host pixel currently under fx to remain
                        // under fx after the scale change).
                        panX = fx - (fx - panX) * ratio;
                        panY = fy - (fy - panY) * ratio;
                        zoom = newZoom;
                        clampPanAndApply();
                        return true;
                    }
                    @Override public void onScaleEnd(ScaleGestureDetector d) {
                        pinching = false;
                    }
                });
    }

    /** Apply current zoom/pan as View transforms. Touch events are
     *  matrix-inverted by Android automatically, so motion coordinates
     *  reported to onTouchEvent stay in the un-transformed local space —
     *  no manual remapping required for cursor / direct-touch dispatch. */
    private void applyTransform() {
        setPivotX(0f);
        setPivotY(0f);
        setScaleX(zoom);
        setScaleY(zoom);
        setTranslationX(panX);
        setTranslationY(panY);
    }

    /** Clamp pan so the scaled surface can't be dragged completely off the
     *  visible area. At zoom=1 this snaps pan to (0,0). */
    private void clampPanAndApply() {
        int w = getWidth();
        int h = getHeight();
        if (w > 0 && h > 0) {
            float scaledW = w * zoom;
            float scaledH = h * zoom;
            float minX = w - scaledW; // negative or zero
            float minY = h - scaledH;
            if (zoom <= 1.001f) {
                panX = 0f;
                panY = 0f;
            } else {
                if (panX > 0) panX = 0;
                if (panX < minX) panX = minX;
                if (panY > 0) panY = 0;
                if (panY < minY) panY = minY;
            }
        }
        applyTransform();
    }

    /** Reset zoom/pan back to 1× / centered. Called from the FAB menu. */
    public void resetZoom() {
        zoom = 1.0f;
        panX = panY = 0f;
        clampPanAndApply();
    }

    public boolean isZoomed() { return zoom > 1.001f; }

    /** Enable / disable view-level pinch zoom. When disabled, two-finger
     *  gestures fall through to the regular trackpad / direct-touch path
     *  (which translates them to host scroll events). Snaps view back to
     *  1× when toggled off so the user doesn't have a permanently-zoomed
     *  surface after disabling. */
    public void setZoomEnabled(boolean enabled) {
        this.zoomEnabled = enabled;
        if (!enabled) {
            pinching = false;
            panning = false;
            resetZoom();
        }
    }
    public boolean isZoomEnabled() { return zoomEnabled; }

    private void stopReaders() {
        events.stop();
        removeCallbacks(feedback);
        feedbackQueued.set(false);
        audioPump.stop();
    }

    /**
     * Close admission on the UI thread. The last draw and both SDK readers
     * must finish before the owner may destroy this client or attach another.
     * Timeout is a UI notification only, never permission to free a handle.
     */
    void retireClient(java.util.concurrent.Executor worker, long timeoutMs,
                      Runnable onTimeout, Runnable onRetired) {
        if (retiring) throw new IllegalStateException("Retirement already pending");
        cancelTouchInput();
        retiring = true;
        synchronized (inputLock) {
            parsecAlive = false;
        }
        syncPacing();
        main.postDelayed(onTimeout, timeoutMs);

        // The reader and graphics barriers run independently, so a stuck
        // EGL thread cannot leave the old session playing audio.
        int[] remaining = { experimental == null ? 1 : 2 };
        Runnable drained = () -> {
            if (--remaining[0] != 0) return; // both callbacks run on main
            main.removeCallbacks(onTimeout);
            removeCallbacks(feedback);
            feedbackQueued.set(false);
            parsec = null;
            retiring = false;
            onRetired.run();
        };
        if (experimental != null) experimental.retireAsync(drained);
        worker.execute(() -> {
            events.stop();
            audioPump.stop();
            // Never hold the UI input lock while waiting out a blocked draw.
            synchronized (parsecLock) {
                main.post(drained);
            }
        });
    }

    public void setParsec(Parsec parsec) {
        if (retiring) throw new IllegalStateException("Client still in use");
        cancelTouchInput();
        stopReaders();
        if (experimental!=null && this.parsec!=null) experimental.retire();
        synchronized (inputLock) {
            synchronized (parsecLock) {
                this.parsec = parsec;
                this.parsecAlive = parsec != null;
                pacer.reset();
                stats.reset();
                skipped=probes=capped=0;
                drawTicks=sdkCalls=freshResults=slowDraws=drawNs=0;
            }
        }
        syncPacing();
    }

    public void setTrackpadListener(TrackpadListener l) {
        this.trackpadListener = l;
    }

    public void setTrackpadMode(boolean enabled) {
        if (trackpadMode != enabled) cancelGesture();
        this.trackpadMode = enabled;
        if (enabled) {
            if (surfaceWidth > 0 && surfaceHeight > 0) {
                cursorX = surfaceWidth / 2f;
                cursorY = surfaceHeight / 2f;
                sendAbsoluteMotionMapped(cursorX, cursorY);
                notifyCursor(true);
            }
        } else {
            notifyCursor(false);
        }
    }

    public boolean isTrackpadMode() { return trackpadMode; }

    public void setSensitivity(float v) { this.sensitivity = Math.max(0.1f, v); }

    /** Setter for the scroll-sensitivity multiplier. Lower bound at 0.1f to
     *  avoid swallowing scroll entirely; upper bound is enforced by the UI
     *  slider in {@code SettingsPanel}. */
    public void setScrollSensitivity(float v) {
        this.scrollSensitivity = Math.max(0.1f, v);
    }

    /** Resolved per-tick wheel delta (base × user multiplier, rounded). */
    private int scaledTick(int ticks) {
        int out = Math.round(ticks * (float) WHEEL_TICK_BASE * scrollSensitivity);
        // Preserve sign even for very small multipliers — at least one notch
        // in the direction the user is dragging so scroll never feels dead.
        if (out == 0 && ticks != 0) out = ticks > 0 ? 1 : -1;
        return out;
    }

    /** When true, suppress the auto-tap-to-click behaviour so the user can hold
     *  an external mouse button and drag with another finger. */
    public void setExternalButtonHeld(boolean held) { this.externalButtonHeld = held; }

    /** When true, vertical drags on the trackpad are translated to wheel ticks. */
    public void setScrollMode(boolean on) {
        this.scrollMode = on;
        this.scrollAccum = 0f;
    }

    /** Emit a wheel event with the user's scroll-sensitivity multiplier
     *  applied. Called by the on-screen middle-button row when the user
     *  drags up/down on the M button itself. */
    public void sendScrollDelta(int ticksX, int ticksY) {
        synchronized (inputLock) {
            if (parsecAlive && parsec != null) {
                parsec.clientSendMouseWheel(scaledTick(ticksX), scaledTick(ticksY));
            }
        }
    }

    // Some Windows hosts miss a press and release delivered in the same tick.
    // Keep the press immediate and only defer the release of a simulated tap.
    private static final long TAP_HOLD_MS = 20;
    private final Runnable[] pendingUps = new Runnable[4]; // SDK buttons 1..3
    private long leftDownAt;
    private boolean touchActive;
    // One bit per source, indexed by the SDK mouse button (1..5).
    private static final int ROW = 1, KBM = 2, HARDWARE = 4, TOUCH = 8;
    private final int[] buttonOwners = new int[6];

    private void writeButton(int button, boolean pressed) {
        synchronized (inputLock) {
            if (parsecAlive && parsec != null) parsec.clientSendMouseButton(button, pressed);
        }
    }

    private void setButton(int source, int button, boolean pressed) {
        if (button < 1 || button >= buttonOwners.length) return;
        if (pressed && (!parsecAlive || paused)) return;
        int before = buttonOwners[button];
        int after = pressed ? before | source : before & ~source;
        buttonOwners[button] = after;
        if ((before == 0) != (after == 0)) writeButton(button, after != 0);
    }

    public void sendButtonExternal(int button, boolean pressed) {
        setButton(ROW, button, pressed);
    }

    void sendKbmButton(int button, boolean pressed) {
        setButton(KBM, button, pressed);
    }

    private void finishTap(int button) {
        Runnable up = pendingUps[button];
        if (up == null) return;
        removeCallbacks(up);
        pendingUps[button] = null;
        setButton(TOUCH, button, false);
    }

    private void releaseAfter(int button, long delay) {
        if (delay <= 0) {
            setButton(TOUCH, button, false);
            return;
        }
        Runnable up = () -> finishTap(button);
        pendingUps[button] = up;
        postDelayed(up, delay);
    }

    void tapButton(int button) {
        if (!parsecAlive || paused) return;
        finishTap(button);
        if (buttonOwners[button] != 0) return;
        setButton(TOUCH, button, true);
        releaseAfter(button, TAP_HOLD_MS);
    }

    private void pressLeft() {
        finishTap(1);
        setButton(TOUCH, 1, true);
        leftDownAt = android.os.SystemClock.uptimeMillis();
    }

    private void releaseLeft() {
        releaseAfter(1, TAP_HOLD_MS - (android.os.SystemClock.uptimeMillis() - leftDownAt));
    }

    private void cancelLeft() {
        setButton(TOUCH, 1, false);
    }

    private void cancelGesture() {
        cancelDirectPendingClick();
        if (directLeftHeld || tapTapHoldDragActive) cancelLeft();
        directLeftHeld = tapTapHoldDragActive = twoFingerScroll = false;
        touchActive = panning = pinching = false;
        lastTapUpMs = 0;
    }

    private void cancelTouchInput() {
        cancelGesture();
        for (int button = 1; button < pendingUps.length; button++) finishTap(button);
        for (int button = 1; button < buttonOwners.length; button++) {
            if (buttonOwners[button] != 0) writeButton(button, false);
            buttonOwners[button] = 0;
        }
        externalButtonHeld = false;
        lastMouseButtons = 0;
    }

    public void setHostDimensions(int w, int h) {
        if (w > 0) this.hostWidth = w;
        if (h > 0) this.hostHeight = h;
    }

    /** Called by ParsecActivity when the visible view is resized (fold/unfold, rotation).
     *  Note: this does NOT push dimensions to Parsec directly — the GL renderer's
     *  onSurfaceChanged is the authoritative source and runs against the actual
     *  EGL surface size. Passing root dimensions here would race with that and
     *  could leave the host renderer with the wrong viewport (off-center). */
    public void onClientResize(int width, int height) {
        // Only update bookkeeping if it isn't already matching the GL side.
        if (surfaceWidth != width || surfaceHeight != height) {
            surfaceWidth = width;
            surfaceHeight = height;
        }
        // Re-center cursor to the new viewport
        cursorX = width / 2f;
        cursorY = height / 2f;
        if (trackpadMode) notifyCursor(true);
    }

    /** Wipe transient input state so a fold/unfold (which can drop touch events
     *  mid-gesture) doesn't leave us with phantom held buttons, stuck scroll
     *  mode, or a frozen finger position. Releases all mouse buttons on the
     *  host side, clears scroll accumulation, and re-centers the cursor. */
    public void resetTouchState() {
        cancelTouchInput();
        scrollMode = false;
        scrollAccum = 0f;
        downTime = 0L;
        downX = downY = 0f;
        lastX = lastY = 0f;
        twoFingerScrollAccum = 0f;
        twoFingerLastCentroidY = 0f;
        if (surfaceWidth > 0 && surfaceHeight > 0) {
            cursorX = surfaceWidth / 2f;
            cursorY = surfaceHeight / 2f;
            if (trackpadMode) {
                sendAbsoluteMotionMapped(cursorX, cursorY);
                notifyCursor(true);
            }
        }
    }

    public void renderInit() {
        Settings settings=new Settings(getContext());
        renderInit(settings.experimentalRenderer(),settings.presentationTiming());
    }

    void renderInit(boolean useEgl) { renderInit(useEgl,true); }

    void renderInit(boolean useEgl,boolean advanced) {
        if (useEgl) {
            experimental=new PortalEglView(getContext(),stats,advanced,new PortalEglView.Client() {
                @Override public void resize(int w,int h) { resizeVideo(w,h); }
                @Override public boolean draw(DisplayPacer timing) { return drawVideo(timing); }
                @Override public void releaseGraphics() {
                    synchronized (parsecLock) {
                        // Retirement closes admission before releasing GL resources.
                        if (parsec != null) parsec.clientGLDestroy();
                    }
                }
                @Override public void fallback(boolean safe) {
                    if (!initialized) return;
                    new Settings(getContext()).experimentalRenderer(false);
                    if (!safe) {
                        android.widget.Toast.makeText(getContext(),"Display reset. Reconnect with the standard renderer.",
                                android.widget.Toast.LENGTH_LONG).show();
                        if (getContext() instanceof android.app.Activity a) a.finish();
                        return;
                    }
                    experimental.close();
                    removeView(experimental);
                    experimental=null;
                    installStandard();
                    syncPacing();
                    android.widget.Toast.makeText(getContext(),"Using the standard renderer",
                            android.widget.Toast.LENGTH_SHORT).show();
                }
            });
            addView(experimental,LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT);
        } else installStandard();
        initialized=true;
        syncPacing();
    }

    private void resizeVideo(int width,int height) {
        android.view.Display display=getDisplay();
        if (display!=null) {
            float hz=display.getRefreshRate();
            if (hz>=30 && hz<=240) displayPeriod=Math.round(1e9/hz);
        }
        surfaceWidth=width;
        surfaceHeight=height;
        if (cursorX==0f && cursorY==0f) {
            cursorX=width/2f;
            cursorY=height/2f;
        }
        synchronized (parsecLock) {
            if (parsecAlive) parsec.clientSetDimensions(width,height);
        }
        if (trackpadMode) notifyCursor(true);
    }

    private void installStandard() {
        standard=new GLSurfaceView(getContext());
        standard.setEGLContextClientVersion(2);
        standard.setRenderer(new GLSurfaceView.Renderer() {
            private int lastInterval=-1;
            @Override public void onSurfaceCreated(GL10 gl,javax.microedition.khronos.egl.EGLConfig config) {}
            @Override public void onSurfaceChanged(GL10 gl,int width,int height) {
                lastInterval=-1;
                resizeVideo(width,height);
            }
            @Override public void onDrawFrame(GL10 gl) {
                int interval=lowLatency && android.os.Build.DEVICE.equals("bengal_515") ? 0 : 1;
                if (interval!=lastInterval) {
                    if (!EGL14.eglSwapInterval(EGL14.eglGetCurrentDisplay(),interval))
                        android.util.Log.w("PortalTiming","Default EGL pacing retained");
                    lastInterval=interval;
                }
                drawVideo(null);
            }
        });
        standard.setPreserveEGLContextOnPause(true);
        addView(standard,LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT);
        if (paused) standard.onPause();
    }

    private boolean drawVideo(DisplayPacer timing) {
        synchronized (parsecLock) {
            if (!parsecAlive) return false;
            long start=System.nanoTime();
            if (timing==null) pacer.begin(start,lowLatency,displayPeriod,false);
            else pacer.begin(start,lowLatency,timing.periodNs(),timing.isLate());
            int freshCount=0, calls=0;
            boolean fresh;
            long now;
            do {
                fresh=parsec.clientGLRenderFrame();
                calls++;
                if (fresh) freshCount++;
                now=System.nanoTime();
                long remaining=timing==null ? Long.MAX_VALUE : timing.remaining(now);
                if (!parsecAlive || !pacer.another(fresh,calls,now-start,remaining)) break;
            } while (true);
            if (timing!=null) timing.requestDrainTime(pacer.needsTime());
            drawTicks++;
            sdkCalls+=calls;
            freshResults+=freshCount;
            drawNs+=now-start;
            if (now-start>=(timing==null ? displayPeriod : timing.periodNs())) slowDraws++;
            if (calls>1) probes++;
            if (pacer.atLimit(calls) && fresh) capped++;
            if (freshCount==0) return false;
            if (stats.enabled()) stats.frame(start,System.nanoTime());
            skipped+=freshCount-1;
            framesRendered++;
            return true;
        }
    }

    public void shutdown() {
        setParsec(null);
        initialized=false;
        if (experimental!=null) experimental.close();
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        super.onTouchEvent(ev);
        if (!parsecAlive || paused) return true;
        if (ev.getActionMasked()==MotionEvent.ACTION_DOWN) requestUnbufferedDispatch(ev);

        // External mouse / trackpad input (Bluetooth, USB, DeX, ChromeOS) —
        // route to a dedicated handler so right-click + middle-click +
        // wheel land on the right host buttons.
        if (isMouseSource(ev)) return handleMouseTouchEvent(ev);

        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) {
            cancelGesture();
            return true;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            if (touchActive) cancelGesture();
            touchActive = true;
        }
        if (!touchActive) return true;
        if (action == MotionEvent.ACTION_UP) touchActive = false;

        // Zoom mode is opt-in via the FAB. When it's OFF, every touch flows
        // straight to the regular trackpad / direct handler — pinches become
        // scroll/touch events on the host, matching how a real precision
        // touchpad behaves.
        if (zoomEnabled) {
            int pointers = ev.getPointerCount();
            if (action == MotionEvent.ACTION_POINTER_DOWN && pointers == 2) {
                cancelGesture();
                touchActive = true;
                // While zoom mode is active, the 2-finger drag pans the
                // surface unconditionally (matches RustDesk). At 1× the pan
                // is clamped to (0,0) so it's a no-op; the user has to pinch
                // first.
                panning = true;
                panLastCx = centroidX(ev);
                panLastCy = centroidY(ev);
            }
            scaleDetector.onTouchEvent(ev);
            if (action == MotionEvent.ACTION_UP && panning) {
                panning = false;
                return true;
            }

            if (panning && pointers >= 2 && action == MotionEvent.ACTION_MOVE
                    && !pinching) {
                float cx = centroidX(ev);
                float cy = centroidY(ev);
                panX += cx - panLastCx;
                panY += cy - panLastCy;
                panLastCx = cx;
                panLastCy = cy;
                clampPanAndApply();
                return true;
            }
            if (pinching || panning) return true;
        }

        // Under host-requested pointer-lock, absolute positioning is
        // meaningless — always route through the trackpad (delta) path.
        if (relativeMouseMode) return onTrackpadEvent(ev);
        if (trackpadMode) return onTrackpadEvent(ev);
        return onDirectTouchEvent(ev);
    }

    private float panLastCx = 0f, panLastCy = 0f;

    void moveFromStick(int dx,int dy) {
        if (relativeMouseMode) {
            sendRelativeMotion(dx,dy);
        } else if (surfaceWidth>0 && surfaceHeight>0) {
            cursorX=clamp(cursorX+dx*sensitivity,0,surfaceWidth-1);
            cursorY=clamp(cursorY+dy*sensitivity,0,surfaceHeight-1);
            sendAbsoluteMotionMapped(cursorX,cursorY);
            notifyCursor(true);
        }
    }

    /** Send a relative (pointer-lock) motion delta to the host. */
    private void sendRelativeMotion(float dx, float dy) {
        int rx = Math.round(dx * sensitivity);
        int ry = Math.round(dy * sensitivity);
        if (rx == 0 && ry == 0) return;
        synchronized (inputLock) {
            if (parsecAlive && parsec != null) parsec.clientSendMouseMotion(true, rx, ry);
        }
    }

    /** Last-seen mouse button bitmask (BUTTON_PRIMARY, BUTTON_SECONDARY, ...).
     *  We diff against the new state on each event so left→right transitions
     *  generate one release + one press, never a stuck button. */
    private int lastMouseButtons = 0;

    /** Monotonic count of draws with fresh video; the stats overlay diffs this each
     *  second to estimate FPS. */
    private volatile long framesRendered = 0;
    public long framesRenderedSnapshot() { return framesRendered; }

    /** When true, the host has requested relative (pointer-lock / FPS) mouse
     *  mode: touch + hardware-mouse movement is sent as signed deltas via
     *  clientSendMouseMotion(true, dx, dy) instead of absolute coordinates,
     *  and the local cursor is hidden (the host draws its own). Toggled by the
     *  activity's IO pump from Parsec.clientGetCursorRelative(). */
    private volatile boolean relativeMouseMode = false;
    public void setRelativeMouseMode(boolean on) {
        if (relativeMouseMode != on) cancelGesture();
        relativeMouseMode = on;
    }
    public boolean isRelativeMouseMode() { return relativeMouseMode; }

    @Override
    public boolean onGenericMotionEvent(MotionEvent ev) {
        if (!parsecAlive) return false;
        if (!isMouseSource(ev)) return super.onGenericMotionEvent(ev);
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_HOVER_MOVE
                || action == MotionEvent.ACTION_HOVER_ENTER
                || action == MotionEvent.ACTION_HOVER_EXIT) {
            if (relativeMouseMode) {
                // Pointer-lock: send the hardware mouse delta. RELATIVE-source
                // devices report deltas in X/Y directly; absolute-source mice
                // are diffed against the last position.
                sendHardwareMouseRelative(ev);
            } else {
                sendAbsoluteMotionMapped(ev.getX(), ev.getY());
                lastMouseRawX = ev.getX();
                lastMouseRawY = ev.getY();
            }
            return true;
        }
        if (action == MotionEvent.ACTION_SCROLL) {
            float vs = ev.getAxisValue(MotionEvent.AXIS_VSCROLL);
            float hs = ev.getAxisValue(MotionEvent.AXIS_HSCROLL);
            // Parsec wheel y is "positive = scroll down", Android VSCROLL is
            // "positive = away from user = scroll up", so we invert.
            int ticksY = Math.round(-vs);
            int ticksX = Math.round(hs);
            if (ticksY != 0 || ticksX != 0) {
                sendWheel(scaledTick(ticksX), scaledTick(ticksY));
            }
            return true;
        }
        return super.onGenericMotionEvent(ev);
    }

    private float lastMouseRawX = 0f, lastMouseRawY = 0f;

    /** Emit a relative motion delta from a hardware-mouse event for pointer-lock. */
    private void sendHardwareMouseRelative(MotionEvent ev) {
        float dx, dy;
        if ((ev.getSource() & InputDevice.SOURCE_MOUSE_RELATIVE)
                == InputDevice.SOURCE_MOUSE_RELATIVE) {
            // Relative-source device: X/Y already carry the delta.
            dx = ev.getX();
            dy = ev.getY();
        } else {
            dx = ev.getX() - lastMouseRawX;
            dy = ev.getY() - lastMouseRawY;
            lastMouseRawX = ev.getX();
            lastMouseRawY = ev.getY();
        }
        int rx = Math.round(dx);
        int ry = Math.round(dy);
        if (rx == 0 && ry == 0) return;
        synchronized (inputLock) {
            if (parsecAlive && parsec != null) parsec.clientSendMouseMotion(true, rx, ry);
        }
    }

    /** Handle a SOURCE_MOUSE touch event: position update + edge-triggered
     *  button press/release. */
    private boolean handleMouseTouchEvent(MotionEvent ev) {
        // Position update — relative delta under pointer-lock, else absolute.
        if (relativeMouseMode) {
            sendHardwareMouseRelative(ev);
        } else {
            sendAbsoluteMotionMapped(ev.getX(), ev.getY());
            lastMouseRawX = ev.getX();
            lastMouseRawY = ev.getY();
        }

        int now = ev.getActionMasked() == MotionEvent.ACTION_CANCEL ? 0 : ev.getButtonState();
        int changed = now ^ lastMouseButtons;
        if (changed != 0) {
            dispatchMouseButton(changed, now, MotionEvent.BUTTON_PRIMARY,
                    1 /* MOUSE_L */);
            dispatchMouseButton(changed, now, MotionEvent.BUTTON_SECONDARY,
                    3 /* MOUSE_R */);
            dispatchMouseButton(changed, now, MotionEvent.BUTTON_TERTIARY,
                    2 /* MOUSE_MIDDLE */);
            lastMouseButtons = now;
        }
        return true;
    }

    private void dispatchMouseButton(int changed, int now, int androidMask,
                                     int parsecButton) {
        if ((changed & androidMask) == 0) return;
        boolean pressed = (now & androidMask) != 0;
        setButton(HARDWARE, parsecButton, pressed);
    }

    private static boolean isMouseSource(MotionEvent ev) {
        int s = ev.getSource();
        return (s & InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE
            || (s & InputDevice.SOURCE_MOUSE_RELATIVE) == InputDevice.SOURCE_MOUSE_RELATIVE;
    }

    private boolean onDirectTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        int pointers = ev.getPointerCount();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                final float x = ev.getX();
                final float y = ev.getY();
                cursorX = x; cursorY = y;
                // Defer the actual click + position-send briefly so a quick
                // second finger landing within DIRECT_CLICK_DEFER_MS can
                // cancel it. Prevents a stray click+drag at the start of a
                // 2-finger scroll gesture in direct mode.
                cancelDirectPendingClick();
                directPendingClick = () -> {
                    if (directPendingClick == null) return;
                    directPendingClick = null;
                    sendAbsoluteMotionMapped(x, y);
                    pressLeft();
                    directLeftHeld = true;
                };
                postDelayed(directPendingClick, DIRECT_CLICK_DEFER_MS);
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                // Second finger joined — enter two-finger scroll mode. If a
                // direct-mode click was still pending we cancel it cleanly so
                // the host never sees the press. If it had already fired,
                // release the held button so we don't drag-select.
                cancelDirectPendingClick();
                if (directLeftHeld) {
                    cancelLeft();
                    directLeftHeld = false;
                }
                beginTwoFingerScroll(ev);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (twoFingerScroll && pointers >= 2) {
                    updateTwoFingerScroll(ev);
                } else if (!twoFingerScroll && directPendingClick == null) {
                    float x = ev.getX();
                    float y = ev.getY();
                    cursorX = x; cursorY = y;
                    sendAbsoluteMotionMapped(x, y);
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP:
                // Stay in scroll mode until the LAST finger lifts — bouncing
                // back to drag mid-gesture causes spurious clicks.
                return true;
            case MotionEvent.ACTION_UP: {
                if (twoFingerScroll) {
                    maybeFireTwoFingerTap(ev);
                    twoFingerScroll = false;
                } else if (directLeftHeld) {
                    releaseLeft();
                    directLeftHeld = false;
                } else if (directPendingClick != null) {
                    cancelDirectPendingClick();
                    sendAbsoluteMotionMapped(ev.getX(), ev.getY());
                    tapButton(1);
                }
                return true;
            }
        }
        return true;
    }

    private void cancelDirectPendingClick() {
        if (directPendingClick != null) {
            removeCallbacks(directPendingClick);
            directPendingClick = null;
        }
    }

    private boolean onTrackpadEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        int pointers = ev.getPointerCount();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                lastX = ev.getX();
                lastY = ev.getY();
                downX = lastX;
                downY = lastY;
                downTime = ev.getEventTime();
                // Snapshot the cursor so we can roll it back if a second
                // finger lands and turns this into a 2-finger scroll.
                gestureStartCursorX = cursorX;
                gestureStartCursorY = cursorY;
                notifyCursor(true);

                // Tap-tap-hold drag: if this DOWN follows a quick recent tap-up
                // near the same spot, engage left-button drag for this gesture.
                long sinceLastTap = downTime - lastTapUpMs;
                float distFromLastTap = Math.abs(downX - lastTapUpX) + Math.abs(downY - lastTapUpY);
                if (lastTapUpMs > 0
                        && sinceLastTap <= TAP_TAP_HOLD_WINDOW_MS
                        && distFromLastTap <= TAP_TAP_HOLD_SLOP_PX
                        && !externalButtonHeld) {
                    tapTapHoldDragActive = true;
                    pressLeft();
                }
                // Consume the trigger either way so a slow third tap doesn't
                // re-engage drag.
                lastTapUpMs = 0L;
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                // Second finger → two-finger scroll. If a tap-tap-hold drag was
                // in progress, release the left button so we don't drag-select.
                if (tapTapHoldDragActive) {
                    cancelLeft();
                    tapTapHoldDragActive = false;
                }
                // Restore the cursor to where the gesture started so the brief
                // one-finger drift before finger 2 landed doesn't leak through
                // to the host as a small mouse move.
                cursorX = gestureStartCursorX;
                cursorY = gestureStartCursorY;
                sendAbsoluteMotionMapped(cursorX, cursorY);
                notifyCursor(true);
                beginTwoFingerScroll(ev);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (twoFingerScroll) {
                    // Stays engaged for the entire gesture even after one
                    // finger has lifted. Without this, the intermediate MOVE
                    // event between ACTION_POINTER_UP and ACTION_UP would
                    // compute dx = currentX - lastX where lastX was set at
                    // ACTION_DOWN before any scroll happened — leaking the
                    // full finger travel as a final cursor jump.
                    if (pointers >= 2) updateTwoFingerScroll(ev);
                    return true;
                }
                float dx = ev.getX() - lastX;
                float dy = ev.getY() - lastY;
                lastX = ev.getX();
                lastY = ev.getY();
                if (scrollMode) {
                    // Middle-button scroll mode: vertical drag → wheel ticks.
                    scrollAccum += dy;
                    int ticks = (int) (scrollAccum / SCROLL_PX_PER_TICK);
                    if (ticks != 0) {
                        scrollAccum -= ticks * SCROLL_PX_PER_TICK;
                        // Parsec wheel: positive y = scroll down (SDK header).
                        sendWheel(0, scaledTick(ticks));
                    }
                } else if (relativeMouseMode) {
                    // Pointer-lock: emit relative deltas, host owns the cursor.
                    sendRelativeMotion(dx, dy);
                } else {
                    cursorX = clamp(cursorX + dx * sensitivity, 0, surfaceWidth - 1);
                    cursorY = clamp(cursorY + dy * sensitivity, 0, surfaceHeight - 1);
                    sendAbsoluteMotionMapped(cursorX, cursorY);
                    notifyCursor(true);
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                // Sync lastX/Y to whichever finger remains so if scroll mode
                // somehow ends mid-gesture, a subsequent MOVE doesn't fire a
                // huge cursor jump from stale ACTION_DOWN coordinates.
                int upIdx = ev.getActionIndex();
                int remainingIdx = upIdx == 0 ? 1 : 0;
                if (remainingIdx < ev.getPointerCount()) {
                    lastX = ev.getX(remainingIdx);
                    lastY = ev.getY(remainingIdx);
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (twoFingerScroll) {
                    maybeFireTwoFingerTap(ev);
                    twoFingerScroll = false;
                    return true;
                }
                if (tapTapHoldDragActive) {
                    releaseLeft();
                    tapTapHoldDragActive = false;
                    return true;
                }
                long dt = ev.getEventTime() - downTime;
                float totalDx = ev.getX() - downX;
                float totalDy = ev.getY() - downY;
                boolean moved = (totalDx * totalDx + totalDy * totalDy) > TAP_SLOP_PX * TAP_SLOP_PX;
                // Tap-to-click is suppressed while an external mouse button is held
                // (the user is mid-click-drag) and while in scroll mode.
                if (!moved && dt <= TAP_MAX_MS && !externalButtonHeld && !scrollMode) {
                    tapButton(1);
                    // Remember this tap so a quick follow-up tap-and-hold can
                    // promote into a click-drag gesture.
                    lastTapUpMs = ev.getEventTime();
                    lastTapUpX = ev.getX();
                    lastTapUpY = ev.getY();
                }
                return true;
            }
        }
        return true;
    }

    private void beginTwoFingerScroll(MotionEvent ev) {
        twoFingerScroll = true;
        twoFingerScrollAccum = 0f;
        twoFingerScrollAccumX = 0f;
        twoFingerScrollFired = false;
        twoFingerLastCentroidY = centroidY(ev);
        twoFingerLastCentroidX = centroidX(ev);
        twoFingerDownTime = ev.getEventTime();
        twoFingerDownCentroidY = twoFingerLastCentroidY;
        twoFingerDownCentroidX = twoFingerLastCentroidX;
    }

    private void updateTwoFingerScroll(MotionEvent ev) {
        float cy = centroidY(ev);
        float cx = centroidX(ev);
        float dy = cy - twoFingerLastCentroidY;
        float dx = cx - twoFingerLastCentroidX;
        twoFingerLastCentroidY = cy;
        twoFingerLastCentroidX = cx;
        twoFingerScrollAccum += dy;
        twoFingerScrollAccumX += dx;
        int ticksY = (int) (twoFingerScrollAccum  / SCROLL_PX_PER_TICK);
        int ticksX = (int) (twoFingerScrollAccumX / SCROLL_PX_PER_TICK);
        if (ticksY != 0 || ticksX != 0) {
            twoFingerScrollAccum  -= ticksY * SCROLL_PX_PER_TICK;
            twoFingerScrollAccumX -= ticksX * SCROLL_PX_PER_TICK;
            // Parsec wheel.x: positive = scroll right; wheel.y: positive = down
            sendWheel(scaledTick(ticksX), scaledTick(ticksY));
            twoFingerScrollFired = true;
        }
    }

    /** Emit a right-click if the just-ended two-finger gesture qualifies as a
     *  tap (short duration, minimal centroid drift, no wheel ticks fired).
     *  Matches Windows precision touchpad / macOS secondary-click. */
    private void maybeFireTwoFingerTap(MotionEvent ev) {
        if (twoFingerScrollFired) return;
        long dt = ev.getEventTime() - twoFingerDownTime;
        if (dt > TWO_FINGER_TAP_MAX_MS) return;
        float totalDx = Math.abs(twoFingerLastCentroidX - twoFingerDownCentroidX);
        float totalDy = Math.abs(twoFingerLastCentroidY - twoFingerDownCentroidY);
        if (totalDx + totalDy > TWO_FINGER_TAP_SLOP_PX) return;
        tapButton(3);
    }

    private float centroidY(MotionEvent ev) {
        int n = ev.getPointerCount();
        if (n <= 0) return 0f;
        float sum = 0f;
        for (int i = 0; i < n; i++) sum += ev.getY(i);
        return sum / n;
    }

    private float centroidX(MotionEvent ev) {
        int n = ev.getPointerCount();
        if (n <= 0) return 0f;
        float sum = 0f;
        for (int i = 0; i < n; i++) sum += ev.getX(i);
        return sum / n;
    }

    private float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /**
     * Absolute mouse motion in Parsec's SDK is interpreted in the client-window
     * coordinate space configured via ParsecClientSetDimensions — NOT the host's
     * native desktop resolution. Parsec handles the host-side mapping internally,
     * so we just forward the raw client coordinates to get 1:1 behaviour.
     */
    private void sendAbsoluteMotionMapped(float clientX, float clientY) {
        int w = surfaceWidth > 0 ? surfaceWidth : 1;
        int h = surfaceHeight > 0 ? surfaceHeight : 1;
        int ix = (int) clamp(clientX, 0, w - 1);
        int iy = (int) clamp(clientY, 0, h - 1);
        sendAbsoluteMotion(ix, iy);
    }

    private void sendAbsoluteMotion(int x, int y) {
        synchronized (inputLock) {
            if (parsecAlive && parsec != null) parsec.clientSendMouseMotion(false, x, y);
        }
    }

    private void sendWheel(int x, int y) {
        synchronized (inputLock) {
            if (parsecAlive && parsec != null) parsec.clientSendMouseWheel(x, y);
        }
    }

    private void notifyCursor(final boolean visible) {
        if (trackpadListener == null) return;
        if (android.os.Looper.myLooper()==android.os.Looper.getMainLooper()) {
            trackpadListener.onTrackpadCursorChanged(cursorX,cursorY,visible);
        } else {
            // Only a surface resize needs to marshal the update to the UI.
            post(()->{
                if (parsecAlive && trackpadListener!=null && trackpadMode && !relativeMouseMode)
                    trackpadListener.onTrackpadCursorChanged(cursorX,cursorY,visible);
            });
        }
    }
}
