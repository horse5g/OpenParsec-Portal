package com.example.parsecdemo;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import parsec.bindings.Parsec;

public class ParsecActivity extends Activity {
    /** Diagnostic: when true, overlays a visible tile grid. */
    private static final boolean DEBUG_GRID = false;
    /** Stealth tile grid that keeps the SurfaceView routed through the window
     *  compositor (prevents the overlay-Views from being clipped beneath the
     *  GL surface on hardware-overlay-capable devices). Tiles are alpha=0x01,
     *  not visible to the eye but tracked by the compositor. */
    private static final boolean STEALTH_GRID = true;
    private static final int DEBUG_TILE_PX = 30;
    private static final int DEBUG_GAP_PX = 12;

    private Parsec parsec;
    private ClientGLSurface surface;
    private final StreamWifi streamWifi = new StreamWifi();

    private void syncStreamWifi() {
        streamWifi.update(this, resumed && surface != null
                && parsec != null && settings.wifiLatency());
    }
    private ConnectionScene scene;
    private View cursorView;
    private FrameLayout root;
    private FrameLayout debugGrid;
    private SessionFab fab;
    private long lastMenuPress=-1000;
    private int menuAxis;
    private Runnable unregisterMenu;
    boolean menuOpen(){return fab!=null && fab.isMenuOpen();}

    private void toggleMicMenu() {
        if(!resumed || !hasWindowFocus() || fab==null ||
                (settingsOverlay!=null && !(settingsOverlay instanceof KbmPanel)) ||
                ConsoleUi.Sheet.current(this)!=null) return;
        long now=android.os.SystemClock.elapsedRealtime();
        // The same physical press may arrive via both HID and Android.
        if(now-lastMenuPress<210)return;
        lastMenuPress=now;
        if(settingsOverlay instanceof KbmPanel panel)panel.toggleListening();
        else fab.toggleMenu();
    }
    void menuChanged() {
        menuAxis=0;
        if (!menuOpen() && surface!=null) surface.recoverVideo();
        if(menuOpen()) {
            controller.release();
            if(virtualGamepad!=null) virtualGamepad.releaseTouches();
            gamepad.touch.release();
            if(Build.VERSION.SDK_INT>=33)registerMenuBack();
        } else if(unregisterMenu!=null) {
            unregisterMenu.run();
            unregisterMenu=null;
        }
        // A reconnect may have completed while the overlay prevented link creation.
        updateLink();
    }
    @android.annotation.TargetApi(33)
    private void registerMenuBack() {
        android.window.OnBackInvokedDispatcher dispatcher=getOnBackInvokedDispatcher();
        android.window.OnBackInvokedCallback back=fab::hideMenu;
        dispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY,back);
        unregisterMenu=()->dispatcher.unregisterOnBackInvokedCallback(back);
    }
    // Temporary visibility is scoped to the stream, independent of Never Show Overlay.
    private boolean uiHidden;
    private Runnable unregisterReveal;
    private MotionEvent edgeDown;
    private ImageButton keyboardButton;
    private EditText keyboardCapture;
    private boolean ignoreCaptureChange = false;
    private MouseButtonRow mouseButtonRow;
    private ImeAccessoryBar imeBar;
    private int imeAccessoryHeightPx;
    private int heldButtonCount = 0; // tracks how many virtual buttons are pressed
    private FrameLayout settingsOverlay;
    private int settingsKey;
    private Settings settings;
    /** When the IME pushes a user-positioned mouse row out of the way, we
     *  stash the original Y here and restore it when the IME closes. Null
     *  while the user-positioned row is in its normal place. */
    private Float mouseRowImeBackupY = null;

    /** Tracks the active gesture for the 4-finger recovery tap. We reset both
     *  the FAB and the mouse-button row when a single tap reaches 4 fingers
     *  down (so users can rescue them if they drift offscreen). */
    private int gestureMaxPointerCount = 0;
    private long gestureStartMs = 0L;
    private static final long FOUR_FINGER_TAP_WINDOW_MS = 500L;

    /** Connection credentials, cached so the user can reconnect from the FAB
     *  menu without bouncing back through the host list. */
    private String connSessionId;
    private String connPeerId;

    /** Virtual on-screen gamepad overlay; null when hidden. */
    private PortalPlayback playback;
    private int audioDelayMs;
    int audioDelayMs() { return audioDelayMs; }
    void setAudioDelayMs(int ms) {
        audioDelayMs=Math.max(0,Math.min(1000,ms));
        if (parsec!=null) parsec.clientAudioDelay(audioDelayMs);
    }
    private DualSenseLink dualSense;
    private boolean pairingOffered;
    private View pairPrompt;
    private volatile boolean resumed;
    private boolean linked;
    private boolean kbmMode, padDetached;
    private KbmMapper mappings;
    private boolean stickFramePosted;
    private final Runnable stickFrame=()->{
        stickFramePosted=false;
        if(kbmMode && mappings!=null) {
            if(forwardController()) mappings.tick(System.nanoTime());
            else mappings.release();
        }
    };

    private void loadKbm() {
        if(kbmMode) gamepad.keyboard(null);
        root.removeCallbacks(stickFrame);
        stickFramePosted=false;
        mappings=new KbmMapper(settings.kbmBindings(),new KbmMapper.Output() {
            public void key(int code,boolean pressed) { sendKey(code,pressed); }
            public void click(int button,boolean pressed) {
                if (surface != null) surface.sendKbmButton(button, pressed);
            }
            public void scroll(int ticks) {
                if(parsec!=null)parsec.clientSendMouseWheel(0,ticks);
            }
            public void move(int dx,int dy) { if(surface!=null)surface.moveFromStick(dx,dy); }
            public void requestTick() {
                if(stickFramePosted)return;
                stickFramePosted=true;
                root.postOnAnimation(stickFrame);
            }
        });
        if(kbmMode)gamepad.keyboard(mappings);
    }

    private void openMappings() {
        if(settingsOverlay!=null)return;
        controller.release();
        gamepad.touch.release();
        if(dualSense!=null)dualSense.suspendInput(true);
        settingsOverlay=new KbmPanel(this,settings,this::closeSettings,this::loadKbm);
        root.addView(settingsOverlay,FrameLayout.LayoutParams.MATCH_PARENT,FrameLayout.LayoutParams.MATCH_PARENT);
    }

    private void swapInput() {
        controller.release();
        if(virtualGamepad!=null)toggleVirtualGamepad();
        if(!kbmMode && mappings==null)loadKbm();
        kbmMode=!kbmMode;
        gamepad.keyboard(kbmMode?mappings:null);
        if(!kbmMode && padDetached) setPadDetached(false);
        else {
            updateLink();
            buildSessionFab();
        }
        Toast.makeText(this,kbmMode?"Keyboard & mouse":"Gamepad mode",Toast.LENGTH_SHORT).show();
    }

    private void setPadDetached(boolean detached) {
        controller.release();
        if(virtualGamepad!=null)toggleVirtualGamepad();
        padDetached=detached;
        gamepad.setDetached(detached);
        if(dualSense!=null)dualSense.disconnectPad(detached);
        updateLink();
        buildSessionFab();
        String message=detached?"Gamepad disconnected":"Gamepad enabled";
        if(linked && detached) message=dualSense.supportsDisconnect()?"Disconnecting gamepad…":
                "Input paused. Update PortalDualSense.exe to remove the USB pad.";
        Toast.makeText(this,message,Toast.LENGTH_SHORT).show();
    }

    private boolean pausePassthrough() {
        return !resumed || !hasWindowFocus() || settingsOverlay!=null || menuOpen() || kbmMode || padDetached;
    }

    boolean linkEnabled() {
        return resumed && surface != null && parsec != null && settings != null
                && settings.physicalController() && DualSenseLink.permitted(this,connPeerId);
    }

    void updateLink() {
        if (!resumed && !isFinishing() && dualSense!=null) {
            dualSense.suspendInput(true);
            return;
        }
        if (!linkEnabled()) {
            if(resumed && surface!=null && parsec!=null && connPeerId!=null && settings!=null
                    && settings.physicalController() && DualSenseLink.canOffer(this)) {
                if(!pairingOffered && hasWindowFocus() && !menuOpen() && settingsOverlay==null)offerPairing();
                return;
            }
            stopLink();
            return;
        }
        // The Portal shade takes focus without pausing this Activity. Keep
        // the USB device enumerated but never relay input from an overlay.
        boolean suspended = pausePassthrough();
        if (dualSense != null) {
            dualSense.suspendInput(suspended);
        } else if (hasWindowFocus() && settingsOverlay==null && !menuOpen()) {
            startLink(suspended);
        }
    }

    private void dismissPairPrompt() {
        if(pairPrompt!=null)root.removeView(pairPrompt);
        pairPrompt=null;
    }

    private void offerPairing() {
        pairingOffered=true;
        dualSense=new DualSenseLink(this,true,(up,message,code)->{
            if(code!=null) {
                if(!resumed || !hasWindowFocus() || menuOpen() || settingsOverlay!=null) {stopLink();return;}
                showPairPrompt(code);
            } else if("Paired".equals(message)) {
                stopLink();
                updateLink();
            } else if(pairPrompt!=null) stopLink();
        },null,connPeerId);
    }

    // Leave the streamed PC visible so the two codes can be compared.
    void showPairPrompt(String code) {
        dismissPairPrompt();
        LinearLayout prompt=new LinearLayout(this);
        prompt.setGravity(Gravity.CENTER_VERTICAL);
        prompt.setBackground(ConsoleUi.panel(this));
        prompt.setClickable(true);
        int margin=ConsoleUi.dp(this,14);
        prompt.setPadding(margin,margin,margin,margin);
        TextView label=ConsoleUi.text(this,"Pair this PC?   "+code,18,ConsoleUi.WHITE);
        prompt.addView(label,-2,-2);
        TextView cancel=ConsoleUi.pill(this,"Cancel",this::stopLink);
        cancel.setBackground(ConsoleUi.states(this,0x22ffffff,25));
        cancel.setTextColor(ConsoleUi.WHITE);
        TextView yes=ConsoleUi.pill(this,"Codes match",()->{
            if(dualSense!=null)dualSense.confirm();
            dismissPairPrompt();
        });
        for(TextView button:new TextView[]{cancel,yes}) {
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-2,ConsoleUi.dp(this,44));
            params.leftMargin=margin;
            button.setPadding(margin,0,margin,0);
            prompt.addView(button,params);
        }
        FrameLayout.LayoutParams pos=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        pos.topMargin=margin;
        pairPrompt=prompt;
        root.addView(prompt,pos);
        ConsoleUi.appear(prompt);
    }

    void startLink(boolean suspended) {
        dualSense = new DualSenseLink(this, false, (up, message, code) -> {
            if(up && message.equals("Game library updated")) {
                launchSelected();
                return;
            }
            if(up && message.startsWith("Steam is updating")) {
                healthHandler.removeCallbacks(launchTimeout);
                healthHandler.postDelayed(launchTimeout,16*60_000L);
                Toast.makeText(this,message,Toast.LENGTH_LONG).show();
                return;
            }
            boolean launched=message.equals("Launch requested") || message.equals("Game running");
            if(up && (launched || message.equals("Could not launch this game") || message.startsWith("Still updating."))) {
                if(launchSent!=null && launched)
                    HomeLibrary.launched(this,connPeerId,launchSent);
                launchSent=null;
                healthHandler.removeCallbacks(launchTimeout);
                Toast.makeText(this,message,Toast.LENGTH_SHORT).show();
                return;
            }
            if (linked == up) {
                if(up && padDetached && message.equals("Gamepad disconnected on PC"))
                    Toast.makeText(this,message,Toast.LENGTH_SHORT).show();
                return;
            }
            if (up && virtualGamepad != null) toggleVirtualGamepad();
            controller.release();
            linked = up;
            gamepad.passthrough(up);
            if(!kbmMode && !padDetached) Toast.makeText(this, up ? "DualSense connected" : "Using standard gamepad",
                    Toast.LENGTH_SHORT).show();
        },this::toggleMicMenu,connPeerId);
        dualSense.suspendInput(suspended);
        dualSense.disconnectPad(padDetached);
    }

    private void stopLink() {
        dismissPairPrompt();
        if (dualSense != null) dualSense.close();
        dualSense = null;
        if (linked) {
            controller.release();
            linked = false;
            gamepad.passthrough(false);
        }
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus && surface!=null) surface.recoverVideo();
        if(!focus) {
            controller.release();
            if(virtualGamepad!=null)virtualGamepad.releaseTouches();
            gamepad.touch.release();
        }
        updateLink();
    }

    private VirtualGamepad virtualGamepad;
    private final GamepadBridge gamepad = new GamepadBridge(new GamepadBridge.Output() {
        @Override public int button(int id, int button, boolean pressed) {
            return parsec == null ? -1 : parsec.clientSendGamepadButton(id, button, pressed);
        }
        @Override public int axis(int id, int axis, int value) {
            return parsec == null ? -1 : parsec.clientSendGamepadAxis(id, axis, value);
        }
        @Override public void unplug(int id) {
            if (parsec != null) parsec.clientSendGamepadUnplug(id);
        }
    });
    private final GamepadInputHandler controller = new GamepadInputHandler(gamepad.physical);

    // ----- IO pump: cursor-mode, clipboard, stats (100ms tick) -----
    private android.os.Handler ioHandler;
    private final Runnable ioPump = this::tickIoPump;
    private static final long IO_PUMP_INTERVAL_MS = 100L;
    private android.os.Vibrator vibrator;
    private android.content.ClipboardManager clipboard;
    /** Stats HUD (latency / FPS), shown when Settings → Show Performance Stats. */
    private PerformanceHud statsView;
    private volatile boolean forcedSoftware;
    private final float[] metrics=new float[4];
    private final long[] sound=new long[10];
    private long lastFrameSnapshot = 0L;
    private long lastFpsSampleMs = 0L;
    private int currentFps = 0;
    private long ioTickCount = 0L;
    /** Tracks the last relative-mode value pushed to the surface so we only
     *  toggle the cursor view / mode on an actual change. */
    private boolean lastRelativeMode = false;

    // ----- Auto-reconnect watchdog -----
    private final Handler healthHandler = new Handler(Looper.getMainLooper());
    private final Runnable healthCheck = this::tickHealthCheck;
    private int consecutiveFailureTicks;
    private final VideoWatchdog videoWatchdog = new VideoWatchdog();

    // The worker owns each new client until clientConnect returns. Only a
    // successful foreground connection becomes visible to input and rendering.
    private final ExecutorService connector = Executors.newSingleThreadExecutor();
    private final Runnable connectionStep = this::advanceConnection;
    private ConnectionPolicy connection;
    private boolean connecting, retiring;
    private static final long RETIRE_TIMEOUT_MS = 2000;
    private Parsec pendingClient;
    private long approvalDeadline;
    private static final long HEALTH_CHECK_INTERVAL_MS = 2500L;
    private static final long INITIAL_CHECK_DELAY_MS   = 5000L;
    private static final int  FAILURE_TICKS_TO_RECONNECT = 2;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = new Settings(this);
        applyOrientationFromSettings();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // SOFT_INPUT_ADJUST_RESIZE causes WindowInsets.ime() to dispatch so
        // we can react when the soft keyboard opens.
        getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                        | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        // Allow FAB shadow + cursor view to render at any edge of the viewport
        // (default FrameLayout clips children to its padding box).
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.setFitsSystemWindows(false);

        scene=new ConnectionScene(this,getIntent().getStringExtra(HostListActivity.EXTRA_PEER_ID),
                getIntent().getStringExtra(HostListActivity.EXTRA_HOST_NAME),
                getIntent().getStringExtra(HostListActivity.EXTRA_GAME));
        root.addView(scene,FrameLayout.LayoutParams.MATCH_PARENT,FrameLayout.LayoutParams.MATCH_PARENT);

        buildSessionFab();

        cursorView = makeCursor();
        FrameLayout.LayoutParams cursorLp = new FrameLayout.LayoutParams(
                cursorSizePx(), cursorSizePx());
        cursorView.setVisibility(View.GONE);
        root.addView(cursorView, cursorLp);

        buildStatsView();

        vibrator = (android.os.Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        clipboard = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);

        setContentView(root);
        applyImmersive(); // re-apply now that root exists so insets are consumed

        // React to layout changes (fold/unfold, rotation, IME). Pushes new dimensions
        // to Parsec so the absolute mouse mapping & rendered resolution stay correct.
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int w = r - l;
            int h = b - t;
            if (surface != null && (w != or - ol || h != ob - ot)) {
                surface.onClientResize(w, h);
            }
        });

        String sessionId = getIntent().getStringExtra(LoginActivity.EXTRA_SESSION_ID);
        String peerId = getIntent().getStringExtra(HostListActivity.EXTRA_PEER_ID);
        if (sessionId == null || peerId == null) {
            connectionStatus("Missing session/peer.");
            return;
        }
        connSessionId = sessionId;
        connPeerId = peerId;
        if(savedInstanceState==null && HomeLibrary.bound(this,peerId)) {
            String selected=getIntent().getStringExtra(HostListActivity.EXTRA_GAME);
            if(HomeLibrary.valid(selected) || HomeLibrary.BIG.equals(selected)) launchPending=selected;
        }
        getIntent().removeExtra(HostListActivity.EXTRA_GAME);

        connection = new ConnectionPolicy(false); // onResume starts the first attempt
    }

    private void buildStreamView() {
        surface = new ClientGLSurface(this);
        surface.setParsec(parsec);
        applySettingsToSurface();
        surface.setTrackpadListener((x, y, visible) -> {
            if (cursorView == null) return;
            if (!visible) { cursorView.setVisibility(View.GONE); return; }
            int size = cursorView.getWidth();
            if (size == 0) size = cursorSizePx();
            cursorView.setTranslationX(x - size / 2f);
            cursorView.setTranslationY(y - size / 2f);
            cursorView.setVisibility(View.VISIBLE);
        });
        root.addView(surface, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        surface.renderInit();
        buildMouseButtonRow();
        buildKeyboardCapture();
        buildKeyboardButton();
        buildImeAccessoryBar();
        if (DEBUG_GRID) {
            root.post(() -> debugGrid = DebugGrid.install(this, root, DEBUG_TILE_PX, DEBUG_GAP_PX));
        } else if (STEALTH_GRID) {
            root.post(() -> debugGrid = DebugGrid.installCornerAnchors(this, root));
        }
    }

    private String launchPending,launchSent;
    private final Runnable launchTimeout=()->{
        if(launchPending==null && launchSent==null)return;
        launchPending=launchSent=null;
        Toast.makeText(this,"No launch confirmation. Check Companion on the PC.",Toast.LENGTH_LONG).show();
    };
    private void launchSelected() {
        if(launchPending==null || dualSense==null || !resumed || parsec==null)return;
        String key=launchPending;
        launchPending=null; // never replay on a repeated catalog or reconnect
        HostExtras.Catalog live=dualSense.extras.catalog;
        if(live!=null && HomeLibrary.bound(this,connPeerId) && dualSense.extras.request(live,live.find(key))) {
            launchSent=key;
        } else {
            healthHandler.removeCallbacks(launchTimeout);
            Toast.makeText(this,"This game is no longer shared. Connected to Desktop.",Toast.LENGTH_LONG).show();
        }
    }

    private void buildSessionFab() {
        List<SessionFab.Item> items = new ArrayList<>();
        items.add(new SessionFab.Item(R.drawable.ic_settings,"Settings", () -> openSettings()));
        items.add(new SessionFab.Item(R.drawable.ic_console_eye,uiHidden?"Show UI":"Hide UI", ()->{
            if(uiHidden)revealSessionUi(); else hideSessionUi();
        }));
        items.add(new SessionFab.Item(kbmMode?R.drawable.ic_console_pad:R.drawable.ic_keyboard,
                kbmMode?"Swap to gamepad":"Swap to KBM",this::swapInput));
        items.add(new SessionFab.Item(R.drawable.ic_console_sliders,"KBM mappings",this::openMappings));
        items.add(new SessionFab.Item(R.drawable.ic_console_pad,
                padDetached?"Reconnect gamepad":"Disconnect gamepad",()->setPadDetached(!padDetached)));
        // Label reflects the CURRENT mode; tapping toggles to the other mode.
        items.add(new SessionFab.Item(R.drawable.ic_console_pointer,
                settings.isTouchpadMode() ? "Mouse: Touchpad" : "Mouse: Direct",
                () -> {
                    String next = settings.isTouchpadMode()
                            ? Settings.CURSOR_DIRECT : Settings.CURSOR_TOUCHPAD;
                    settings.cursorMode(next);
                    if (surface != null) surface.setTrackpadMode(Settings.CURSOR_TOUCHPAD.equals(next));
                    updateMouseButtonRow();
                    buildSessionFab();
                }));
        // Ctrl+Alt+Del — buried in the menu so it isn't fired by accident
        items.add(new SessionFab.Item(R.drawable.ic_keyboard,"Ctrl+Alt+Del", this::sendCtrlAltDel));

        // Zoom is opt-in. When the toggle is OFF, pinch falls through to the
        // regular touch handler so the host receives a normal trackpad-style
        // scroll. Toggle ON to enable view-level pinch/pan without touching
        // the host stream.
        items.add(new SessionFab.Item(R.drawable.ic_console_zoom,
                surface != null && surface.isZoomEnabled() ? "Zoom: On" : "Zoom: Off",
                () -> {
                    if (surface == null) return;
                    surface.setZoomEnabled(!surface.isZoomEnabled());
                    buildSessionFab();
                }));
        // Push the phone's clipboard to the host (best-effort: depends on the
        // host honoring the user-data clipboard id).
        items.add(new SessionFab.Item(R.drawable.ic_console_paste,"Paste to host", this::sendClipboardToHost));
        items.add(new SessionFab.Item(R.drawable.ic_refresh,"Reconnect stream", this::reconnectSession));
        items.add(new SessionFab.Item(R.drawable.ic_console_power,"End stream", true, this::finish));

        if (fab == null) fab = new SessionFab(this, root, items);
        else fab.updateItems(items);
        fab.onMenuChange(this::menuChanged);
        fab.setVisible(controlsVisible());
        if(settingsOverlay!=null)settingsOverlay.bringToFront();
    }

    private void buildMouseButtonRow() {
        if (mouseButtonRow != null) return;
        mouseButtonRow = new MouseButtonRow(this, new MouseButtonRow.ButtonListener() {
            @Override public void onButton(int parsecButton, boolean pressed) {
                if (surface == null) return;
                surface.sendButtonExternal(parsecButton, pressed);
                heldButtonCount = Math.max(0, heldButtonCount + (pressed ? 1 : -1));
                surface.setExternalButtonHeld(heldButtonCount > 0);
            }
            @Override public void onScrollDelta(int ticksX, int ticksY) {
                if (surface == null) return;
                surface.sendScrollDelta(ticksX, ticksY);
            }
            @Override public void onMiddleClick() {
                if (surface == null) return;
                surface.tapButton(2 /* MOUSE_MIDDLE */);
            }
            @Override public void onRepositioned(float xPx, float yPx) {
                // User chose this spot — adopt it as the new resting position
                // and forget any IME-temporary backup.
                settings.mouseRowPosition(xPx, yPx);
                mouseRowImeBackupY = null;
            }
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = dp(16);
        root.addView(mouseButtonRow, lp);
        // Restore previously-saved drag position once the row has been measured.
        mouseButtonRow.post(this::applyMouseRowSavedPosition);
        updateMouseButtonRow();
    }

    private void applyMouseRowSavedPosition() {
        if (mouseButtonRow == null) return;
        float sx = settings.mouseRowX();
        float sy = settings.mouseRowY();
        if (sx < 0 || sy < 0) return; // never dragged → leave at default bottom-center
        // Clamp to current viewport in case rotation / fold changed the bounds.
        float maxX = Math.max(0, root.getWidth()  - mouseButtonRow.getWidth());
        float maxY = Math.max(0, root.getHeight() - mouseButtonRow.getHeight());
        mouseButtonRow.setX(Math.min(Math.max(0, sx), maxX));
        mouseButtonRow.setY(Math.min(Math.max(0, sy), maxY));
    }

    private void updateMouseButtonRow() {
        if (mouseButtonRow == null) return;
        // Show only in touchpad mode; in direct mode the user taps the screen directly.
        mouseButtonRow.setVisibility(settings.isTouchpadMode() && controlsVisible()
                ? View.VISIBLE : View.GONE);
    }

    private boolean controlsVisible() {
        return !uiHidden && !settings.noOverlay();
    }

    private void syncSessionUi() {
        fab.setVisible(controlsVisible());
        updateMouseButtonRow();
        updateKeyboardButton();
        syncStatsHud();
        if (virtualGamepad != null) virtualGamepad.setVisibility(uiHidden ? View.GONE : View.VISIBLE);
    }

    private void hideSessionUi() {
        if (uiHidden) return;
        uiHidden = true;
        if (Build.VERSION.SDK_INT >= 33) registerReveal();
        if (virtualGamepad != null) {
            virtualGamepad.releaseTouches();
            gamepad.touch.release();
        }
        if (mouseButtonRow != null && heldButtonCount > 0) {
            long now = android.os.SystemClock.uptimeMillis();
            MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
            try { mouseButtonRow.dispatchTouchEvent(cancel); }
            finally { cancel.recycle(); }
        }
        if (imeBar != null) {
            imeBar.clearLatchedModifiers();
            imeBar.setVisibility(View.GONE);
        }
        if (keyboardCapture != null) {
            InputMethodManager imm = getSystemService(InputMethodManager.class);
            if (imm != null) imm.hideSoftInputFromWindow(keyboardCapture.getWindowToken(), 0);
            keyboardCapture.clearFocus();
        }
        buildSessionFab();
        syncSessionUi();
        Toast.makeText(this, "Swipe back to show controls", Toast.LENGTH_SHORT).show();
    }

    @android.annotation.TargetApi(33)
    private void registerReveal() {
        android.window.OnBackInvokedDispatcher dispatcher = getOnBackInvokedDispatcher();
        android.window.OnBackInvokedCallback callback = this::revealSessionUi;
        dispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
        unregisterReveal = () -> dispatcher.unregisterOnBackInvokedCallback(callback);
    }

    private void revealSessionUi() {
        if (!uiHidden) return;
        clearEdgeDown();
        uiHidden = false;
        if (unregisterReveal != null) {
            unregisterReveal.run();
            unregisterReveal = null;
        }
        buildSessionFab();
        syncSessionUi();
    }

    @Override public void onBackPressed() {
        if (ConsoleUi.Sheet.current(this)!=null) ConsoleUi.Sheet.current(this).dismiss();
        else if (settingsOverlay instanceof KbmPanel panel) panel.back();
        else if (settingsOverlay != null) closeSettings();
        else if (menuOpen()) fab.hideMenu();
        else if (uiHidden) revealSessionUi();
        else super.onBackPressed();
    }

    /** Tiny transparent EditText that captures soft-keyboard input and
     *  translates each typed character into a ParsecKeycode press/release. */
    private void buildKeyboardCapture() {
        if (keyboardCapture != null) return;
        keyboardCapture = new EditText(this);
        // TYPE_TEXT_FLAG_MULTI_LINE makes Enter insert a newline INTO the
        // capture field instead of firing IME_ACTION_DONE (which would close
        // the soft keyboard). The TextWatcher then translates the inserted
        // '\n' into a Parsec ENTER keypress without dismissing the IME.
        keyboardCapture.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        keyboardCapture.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_ENTER_ACTION
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        keyboardCapture.setBackground(null);
        keyboardCapture.setCursorVisible(false);
        keyboardCapture.setAlpha(0.01f);
        keyboardCapture.setSingleLine(false);
        keyboardCapture.setHorizontallyScrolling(false);
        keyboardCapture.setText(CAPTURE_SENTINEL);
        keyboardCapture.setSelection(1);

        keyboardCapture.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (ignoreCaptureChange) return;
                // Inserted characters
                if (count > before) {
                    for (int i = start + before; i < start + count; i++) {
                        sendCharToHost(s.charAt(i));
                    }
                } else if (count < before) {
                    int dels = before - count;
                    for (int i = 0; i < dels; i++) sendKeyToHost(KeyMap.KEY_BACKSPACE, false);
                }
            }
            @Override public void afterTextChanged(Editable s) {
                if (ignoreCaptureChange) return;
                // Reset to a single sentinel so we can keep detecting backspaces
                // even when the visible text would otherwise be empty. Skip if
                // the text already IS the sentinel (calling setText(" ") on a
                // " "-valued field still re-enters afterTextChanged via some
                // IMEs and would recurse infinitely).
                if (s.length() == 1 && s.charAt(0) == CAPTURE_SENTINEL.charAt(0)) return;
                ignoreCaptureChange = true;
                try {
                    s.replace(0, s.length(), CAPTURE_SENTINEL);
                    keyboardCapture.setSelection(1);
                } finally {
                    ignoreCaptureChange = false;
                }
            }
        });

        keyboardCapture.setOnKeyListener((v, keyCode, event) -> {
            int pk = KeyMap.fromAndroidKey(keyCode);
            if (pk == 0) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                sendKey(pk, true);
                sendKey(pk, false);
                return true;
            }
            return false;
        });

        // 8x8 px is too small for the IME to accept focus on some devices.
        // Keep it tiny but big enough to be a valid input target.
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(48), dp(40),
                Gravity.TOP | Gravity.START);
        lp.leftMargin = -dp(48); // offscreen so it isn't visible to the user
        root.addView(keyboardCapture, lp);
    }

    private static final int PK_LCTRL = 224;
    private static final int PK_LSHIFT = 225;
    private static final int PK_LALT = 226;
    private static final int PK_LGUI = 227;

    /** Non-typeable Private Use Area character used as a placeholder in the
     *  hidden keyboardCapture EditText. Lets us detect backspaces even when
     *  the user has cleared the field, without colliding with any character
     *  a real keyboard can produce (including spacebar — previously this was
     *  ' ' which silently ate every space typed). */
    private static final String CAPTURE_SENTINEL = "";

    /** Send a key press+release surrounded by modifier press/release pairs from
     *  the accessory bar plus an optional implicit shift. One-shot modifiers
     *  are cleared via {@link ImeAccessoryBar#consumeArmedModifiers()}. */
    private void sendWithAccessoryModifiers(int parsecKey, boolean implicitShift) {
        int mods = imeBar != null ? imeBar.currentModifiers() : 0;
        boolean shift = implicitShift || (mods & ImeAccessoryBar.MOD_SHIFT) != 0;
        boolean ctrl  = (mods & ImeAccessoryBar.MOD_CTRL) != 0;
        boolean alt   = (mods & ImeAccessoryBar.MOD_ALT)  != 0;
        boolean meta  = (mods & ImeAccessoryBar.MOD_META) != 0;

        if (ctrl)  sendKey(PK_LCTRL, true);
        if (alt)   sendKey(PK_LALT,  true);
        if (meta)  sendKey(PK_LGUI,  true);
        if (shift) sendKey(PK_LSHIFT, true);
        sendKey(parsecKey, true);
        sendKey(parsecKey, false);
        if (shift) sendKey(PK_LSHIFT, false);
        if (meta)  sendKey(PK_LGUI,  false);
        if (alt)   sendKey(PK_LALT,  false);
        if (ctrl)  sendKey(PK_LCTRL, false);

        if (imeBar != null) imeBar.consumeArmedModifiers();
    }

    private void sendCharToHost(char ch) {
        if (ch == CAPTURE_SENTINEL.charAt(0)) {
            // Sentinel char — used to detect backspaces; don't forward to host.
            return;
        }
        int pk = KeyMap.fromChar(ch);
        if (pk == 0) return;
        sendWithAccessoryModifiers(pk, KeyMap.needsShift(ch));
    }

    private void sendKeyToHost(int parsecKey, boolean withShift) {
        sendWithAccessoryModifiers(parsecKey, withShift);
    }

    private void tickHealthCheck() {
        if (!resumed || isFinishing() || isDestroyed() || parsec == null) return;
        int status = parsec.clientConnectionStatus();
        if (status == 0) {
            consecutiveFailureTicks = 0;
            long now = SystemClock.uptimeMillis();
            if (!surface.isShown() || !surface.hasWindowFocus()) {
                videoWatchdog.reset(parsec.renderProgress(), surface.framesRenderedSnapshot(), now);
            } else if (videoWatchdog.stalled(parsec.renderProgress(), surface.framesRenderedSnapshot(),
                    parsec.clientGetEncodeLatency(), now)) {
                reconnectSession();
                return;
            }
        } else if (status == ConnectionPolicy.APPROVAL) {
            connection = new ConnectionPolicy(true);
            retireSession(status);
            return;
        } else if (!ConnectionPolicy.retryable(status)) {
            retireSession(status);
            return;
        } else if (++consecutiveFailureTicks >= FAILURE_TICKS_TO_RECONNECT) {
            reconnectSession();
            return;
        }
        healthHandler.postDelayed(healthCheck, HEALTH_CHECK_INTERVAL_MS);
    }

    private void startHealthWatchdog() {
        consecutiveFailureTicks = 0;
        healthHandler.removeCallbacks(healthCheck);
        healthHandler.postDelayed(healthCheck, INITIAL_CHECK_DELAY_MS);
        videoWatchdog.reset(parsec.renderProgress(), surface.framesRenderedSnapshot(),
                SystemClock.uptimeMillis());
    }

    private void stopHealthWatchdog() {
        healthHandler.removeCallbacks(healthCheck);
        healthHandler.removeCallbacks(connectionStep);
    }

    // ===================== IO pump (cursor/clipboard/stats) =========

    private void startIoPump() {
        if(launchPending!=null) {
            healthHandler.removeCallbacks(launchTimeout);
            healthHandler.postDelayed(launchTimeout,20000);
            if(dualSense!=null && dualSense.extras.catalog!=null) launchSelected();
        }
        syncStreamWifi();
        updateLink();
        if (settings.physicalController() && !DualSenseLink.permitted(this,connPeerId)) gamepad.ensureAttached();
        if (ioHandler == null) ioHandler = new android.os.Handler(getMainLooper());
        ioHandler.removeCallbacks(ioPump);
        ioTickCount = 0L;
        lastFpsSampleMs = 0L;
        currentFps=-1;
        if (surface != null) surface.peakGapMs();
        syncStatsHud();
        ioHandler.post(ioPump);
    }

    private void stopIoPump() {
        streamWifi.release();
        if (ioHandler != null) ioHandler.removeCallbacks(ioPump);
        // Drop relative mode so a paused/ended session doesn't leave the cursor hidden.
        if (surface != null && lastRelativeMode) {
            surface.setRelativeMouseMode(false);
            lastRelativeMode = false;
        }
    }

    /** Fires every 100ms while connected. Consumes the C-side event state the
     *  event reader accumulates (cursor pointer-lock mode and host
     *  clipboard) and refreshes the stats HUD. */
    private void tickIoPump() {
        if (isFinishing() || isDestroyed() || parsec == null) return;
        ioTickCount++;
        if (ioTickCount%20==0 && surface!=null &&
                android.util.Log.isLoggable("PortalTiming",android.util.Log.DEBUG)) {
            android.util.Log.d("PortalTiming","video ms="+android.os.SystemClock.uptimeMillis()+
                    " "+surface.timingSummary()+" errors="+parsec.renderErrors());
        }

        // --- Relative (pointer-lock) cursor mode ---
        boolean rel;
        try { rel = parsec.clientGetCursorRelative(); }
        catch (Throwable t) { rel = false; }
        if (rel != lastRelativeMode) {
            lastRelativeMode = rel;
            if (surface != null) surface.setRelativeMouseMode(rel);
            // In pointer-lock the host draws its own cursor; hide ours.
            if (rel && cursorView != null) cursorView.setVisibility(View.GONE);
        }

        // --- Host clipboard -> Android clipboard (experimental) ---
        try {
            String clip = parsec.clientPollClipboard();
            if (clip != null && !clip.isEmpty() && clipboard != null) {
                clipboard.setPrimaryClip(
                        android.content.ClipData.newPlainText("Parsec", clip));
            }
        } catch (Throwable ignored) {}

        // --- Stats HUD (refresh ~2x/sec) ---
        if (statsView != null && statsView.getVisibility() == View.VISIBLE
                && (ioTickCount % 5 == 0)) {
            updateStatsHud();
        }

        if (ioHandler != null) ioHandler.postDelayed(ioPump, IO_PUMP_INTERVAL_MS);
    }

    void consumeRumble() {
        if (parsec==null || !resumed) return;
        // --- Controller rumble (host -> client) ---
        try {
            int r = parsec.clientPollRumble();
            if (r >= 0) {
                int big = (r >> 8) & 0xFF;
                int small = r & 0xFF;
                triggerRumble(big, small);
            }
        } catch (Throwable ignored) {}
    }

    /** Vibrate to mirror a gamepad rumble. Scales the larger of the two motor
     *  values into a short device vibration. */
    private void triggerRumble(int big, int small) {
        if (vibrator == null || !vibrator.hasVibrator()) return;
        int amp = Math.max(big, small);
        if (amp <= 0) { vibrator.cancel(); return; }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(android.os.VibrationEffect.createOneShot(
                        60, Math.max(1, Math.min(255, amp))));
            } else {
                vibrator.vibrate(60);
            }
        } catch (Throwable ignored) {}
    }

    private void buildStatsView() {
        statsView = new PerformanceHud(this);
        statsView.setTextColor(ConsoleUi.WHITE);
        statsView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        statsView.setTypeface(Typeface.MONOSPACE);
        statsView.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        lp.topMargin = dp(8);
        lp.leftMargin = dp(8);
        root.addView(statsView, lp);
    }

    /** Show/hide the stats HUD per the current setting. Called on connect and
     *  when the settings panel closes. */
    private void syncStatsHud() {
        if (statsView == null) return;
        boolean visible=!uiHidden && settings.showStats();
        boolean detailed=visible && settings.detailedStats();
        if (surface!=null) surface.stats.enable(detailed);
        statsView.mode(detailed);
        statsView.setVisibility(visible ? View.VISIBLE : View.GONE);
        lastFpsSampleMs=0;
        currentFps=-1;
        if (visible) updateStatsHud();
    }

    private void updateStatsHud() {
        if (parsec == null || statsView == null) return;
        // FPS from the surface frame counter over the elapsed wall time.
        long now = android.os.SystemClock.uptimeMillis();
        if (surface != null) {
            long frames = surface.framesRenderedSnapshot();
            if (lastFpsSampleMs != 0) {
                long dtMs = now - lastFpsSampleMs;
                if (dtMs > 0) currentFps = (int) Math.round((frames - lastFrameSnapshot) * 1000.0 / dtMs);
            }
            lastFrameSnapshot = frames;
            lastFpsSampleMs = now;
        }
        boolean measured=parsec.clientMetrics(metrics);
        float net=metrics[0],enc=metrics[1],dec=metrics[2];
        boolean fallback=measured && metrics[3]!=0;
        StringBuilder sb=new StringBuilder(320);
        sb.append(currentFps<0 ? "—" : currentFps).append(" fresh FPS");
        if (surface!=null) {
            sb.append("   ").append(surface.rendererName());
            if (surface.getDisplay()!=null)
                sb.append(String.format(java.util.Locale.US,"  %.2f Hz",surface.getDisplay().getRefreshRate()));
        }
        if (measured) sb.append(String.format(java.util.Locale.US,
                "\nRTT %.1f   Encode %.1f   Decode %.1f ms",net,enc,dec));
        if (fallback) sb.append("  SW fallback");
        else if (forcedSoftware) sb.append("  SW requested");
        else if (measured) sb.append("  HW assumed");
        if (audioDelayMs>0) sb.append("\nAudio delay +").append(audioDelayMs).append(" ms");
        sb.append('\n').append(gamepad.status());
        if (surface!=null && settings.detailedStats()) {
            sb.append('\n').append(surface.stats.detail());
            sb.append("\nSkipped ").append(surface.skippedFrames())
                    .append("   Peak render gap ").append(surface.peakGapMs()).append(" ms");
            if (parsec.clientAudioStats(sound)) {
                long ready=sound[0]-sound[1];
                if (ready>=0) sb.append(String.format(java.util.Locale.US,
                        "\nMixer + ring  %.1f + %.1f ms",ready/48.,sound[2]/48.));
                if (sound[9]>=0) sb.append("   Head ").append(sound[9]);
                sb.append("\nUnderruns ").append(sound[3]).append("   Restarts ").append(sound[4])
                        .append("   Patches ").append(sound[5]);
                sb.append("\nRetired ").append(sound[6]).append("   Overflow ").append(sound[7]).append(" frames");
                if (sound[8]!=Long.MIN_VALUE) sb.append("\nOutput drift ≈ ").append(sound[8]).append(" ppm");
            }
            sb.append("\nFresh intervals       RTT   ·   0–50 ms");
            statsView.sample(surface.stats,measured ? net : Float.NaN);
        }
        boolean warn=measured && (net>80 || dec>30 || fallback);
        statsView.setTextColor(warn ? 0xffffada0 : ConsoleUi.WHITE);
        statsView.setText(sb.toString());
    }

    private void reconnectSession() {
        if (!resumed || retiring || isFinishing() || isDestroyed() || connection != null) return;
        if (connSessionId == null || connPeerId == null) {
            Toast.makeText(this, "No saved connection to reconnect.", Toast.LENGTH_SHORT).show();
            return;
        }
        connection = new ConnectionPolicy(true);
        if (parsec != null) retireSession(0);
        else advanceConnection();
    }

    // The UI stops using the old client immediately. A late completion still
    // owns it, even if the user has since left the activity.
    private void retireSession(int status) {
        retiring = true;
        stopHealthWatchdog();
        stopIoPump();
        // A client rebuild during automatic recovery still belongs to this
        // session. Close the transport without an end signal for this case.
        if(status==0 && !isFinishing() && !isDestroyed() && connection!=null && dualSense!=null)
            dualSense.allowReconnect();
        stopLink();
        controller.release();
        gamepad.disconnect();
        heldButtonCount = 0;
        if (imeBar != null) imeBar.clearLatchedModifiers();
        Parsec old = parsec;
        parsec = null;
        if (resumed) connectionStatus("Stopping previous stream…");
        surface.retireClient(connector, RETIRE_TIMEOUT_MS, () -> {
            if (!isDestroyed() && !isFinishing()) {
                connectionStatus("Waiting for video to stop. End stream to cancel recovery.");
            }
        }, () -> {
            retiring = false;
            if (isDestroyed() || isFinishing()) {
                dispose(old);
                if (isDestroyed()) {
                    surface.shutdown();
                    connector.shutdown();
                }
                return;
            }
            if (status == ConnectionPolicy.APPROVAL) {
                awaitApproval(old);
            } else {
                dispose(old);
                if (status != 0) showFailure(status);
                else advanceConnection();
            }
        });
    }

    private void dispose(Parsec client) {
        connector.execute(() -> {
            try { client.clientDestroy(); }
            finally { client.destroy(); }
        });
    }

    private boolean online() {
        ConnectivityManager manager = getSystemService(ConnectivityManager.class);
        return manager == null || manager.getActiveNetwork() != null;
    }

    private void connectionStatus(String text) {
        scene.showStatus(text);
    }

    private void showFailure(int status) {
        connection = null;
        connectionStatus(ConnectionPolicy.message(status) + ". Use Reconnect stream to try again.");
    }

    private void advanceConnection() {
        if (!resumed || retiring || isFinishing() || isDestroyed() || connection == null || connecting) return;
        if (pendingClient != null) {
            Parsec client = pendingClient;
            pendingClient = null;
            int status = client.clientConnectionStatus();
            if (status == ConnectionPolicy.APPROVAL) {
                if (SystemClock.elapsedRealtime() >= approvalDeadline) {
                    dispose(client);
                    showFailure(status);
                } else {
                    pendingClient = client;
                    healthHandler.postDelayed(connectionStep, 500);
                }
                return;
            }
            completeAttempt(client, status);
            return;
        }
        if (!online()) {
            connectionStatus("Waiting for network…");
            healthHandler.postDelayed(connectionStep, 1000);
            return;
        }
        connecting = true;
        connectionStatus(surface == null ? "Connecting…" : "Reconnecting…");
        connector.execute(() -> {
            // Teardown of the previous client may have kept this task queued.
            if (!resumed) {
                healthHandler.post(() -> {
                    connecting = false;
                    if (isDestroyed()) connector.shutdown();
                    else advanceConnection();
                });
                return;
            }
            Parsec client = new Parsec();
            client.setLogCallback();
            client.init();
            int status = connectWithConfig(client, connSessionId, connPeerId);
            healthHandler.post(() -> {
                connecting = false;
                if (isDestroyed() || isFinishing()) {
                    dispose(client);
                    if (isDestroyed()) connector.shutdown();
                    return;
                }
                completeAttempt(client, status);
            });
        });
    }

    private void awaitApproval(Parsec client) {
        pendingClient = client;
        approvalDeadline = SystemClock.elapsedRealtime() + ConnectionPolicy.APPROVAL_TIMEOUT_MS;
        connectionStatus("Waiting for host approval…");
        if (resumed) healthHandler.postDelayed(connectionStep, 500);
    }

    private void completeAttempt(Parsec client, int status) {
        if (status == ConnectionPolicy.APPROVAL) {
            awaitApproval(client);
            return;
        }
        if (status != 0) {
            dispose(client);
            long delay = connection.nextDelay(status, online());
            if (delay == ConnectionPolicy.STOP) {
                showFailure(status);
            } else if (resumed) {
                connectionStatus("Connection interrupted. Retrying…");
                healthHandler.postDelayed(connectionStep, delay);
            }
            return;
        }
        if (!resumed) {
            // Recheck the result on resume before starting any pumps.
            pendingClient = client;
            approvalDeadline = SystemClock.elapsedRealtime() + ConnectionPolicy.APPROVAL_TIMEOUT_MS;
            return;
        }
        connection = null;
        parsec = client;
        setAudioDelayMs(audioDelayMs);
        long baseline=surface==null?0:surface.framesRenderedSnapshot();
        if (surface == null) {
            buildStreamView();
        } else {
            surface.setParsec(parsec);
            applySettingsToSurface();
            int w = root.getWidth(), h = root.getHeight();
            if (w > 0 && h > 0) parsec.clientSetDimensions(w, h);
        }
        scene.revealWhenReady(surface::framesRenderedSnapshot,baseline);
        startHealthWatchdog();
        startIoPump();
    }

    boolean touchPadVisible() { return virtualGamepad!=null; }
    boolean canUseTouchPad() { return !linked && !padDetached && !kbmMode; }
    void showTouchPad(boolean show) {
        if (show!=touchPadVisible() && (!show || canUseTouchPad())) toggleVirtualGamepad();
    }

    private void toggleVirtualGamepad() {
        if (linked) {
            Toast.makeText(this, "Turn off DualSense passthrough to use the touch pad",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (virtualGamepad != null) {
            gamepad.touch.release();
            root.removeView(virtualGamepad);
            virtualGamepad = null;
            buildSessionFab();
            return;
        }
        virtualGamepad = new VirtualGamepad(this, gamepad.touch);
        root.addView(virtualGamepad, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        buildSessionFab();
    }

    private boolean forwardController() {
        return resumed && hasWindowFocus() && !menuOpen() && parsec != null && surface != null
                && settingsOverlay == null && settings != null && (kbmMode || settings.physicalController());
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode()==KeyEvent.KEYCODE_MUTE) {
            android.view.InputDevice dev=event.getDevice();
            if(dev!=null && dev.getVendorId()==0x054c && dev.getProductId()==0x0ce6) {
                if(event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0) toggleMicMenu();
                return true;
            }
        }
        if(menuOpen() || (settingsOverlay!=null && !(settingsOverlay instanceof KbmPanel)) || ConsoleUi.Sheet.current(this)!=null)
            MenuFeedback.key(this,event);
        if(menuOpen() && fab.handleMenuKey(event))return true;
        if(ConsoleUi.Sheet.handle(this,event))return true;
        // A Cross/Circle press can close the overlay on key-down. Keep its
        // repeats and release out of the stream even after the overlay is gone.
        if(settingsKey!=0 && event.getKeyCode()==settingsKey) {
            if(event.getAction()==KeyEvent.ACTION_UP) {
                settingsKey=0;
                return true;
            }
            if(event.getRepeatCount()>0)return true;
            settingsKey=0;
        }
        if(settingsOverlay instanceof KbmPanel panel && panel.captureKey(event))return true;
        if (settingsOverlay!=null && (event.getKeyCode()==KeyEvent.KEYCODE_BUTTON_B
                || event.getKeyCode()==KeyEvent.KEYCODE_BUTTON_A)) {
            if(event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0) {
                settingsKey=event.getKeyCode();
                if(event.getKeyCode()==KeyEvent.KEYCODE_BUTTON_B) {
                    if(settingsOverlay instanceof KbmPanel panel)panel.back();
                    else closeSettings();
                }
                else if(getCurrentFocus()!=null) getCurrentFocus().performClick();
            }
            return true;
        }
        // Forward physical gamepad button presses straight to Parsec.
        if (forwardController() && controller.handleKeyEvent(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent ev) {
        if (menuOpen() && GamepadInputHandler.isPad(ev.getDevice())) {
            float y=ev.getAxisValue(MotionEvent.AXIS_HAT_Y);
            if(y==0)y=ev.getAxisValue(MotionEvent.AXIS_Y);
            int dir=y<-.6f?-1:y>.6f?1:0;
            if(dir!=0 && dir!=menuAxis)fab.move(dir);
            menuAxis=dir;
            return true;
        }
        if(settingsOverlay instanceof KbmPanel panel && panel.captureMotion(ev))return true;
        // Forward physical gamepad stick / trigger axis updates.
        if (forwardController() && controller.handleMotionEvent(ev)) return true;
        return super.dispatchGenericMotionEvent(ev);
    }

    /** Send the phone's current clipboard text to the host as Parsec user-data.
     *  Best-effort: whether the host pastes it depends on the host honoring
     *  the reserved clipboard message id. */
    private void sendClipboardToHost() {
        if (parsec == null || clipboard == null) return;
        CharSequence text = null;
        if (clipboard.hasPrimaryClip() && clipboard.getPrimaryClip() != null
                && clipboard.getPrimaryClip().getItemCount() > 0) {
            text = clipboard.getPrimaryClip().getItemAt(0)
                    .coerceToText(this);
        }
        if (text == null || text.length() == 0) {
            Toast.makeText(this, "Clipboard is empty.", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            parsec.clientSendUserData(Parsec.CLIPBOARD_MSG_ID, text.toString());
            Toast.makeText(this, "Sent clipboard to host.", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Toast.makeText(this, "Couldn't send clipboard.", Toast.LENGTH_SHORT).show();
        }
    }

    /** Fire the Ctrl+Alt+Del chord as a single sequence. Note: by default
     *  Windows blocks software-injected SAS; to make this work the host needs
     *  {@code host_ctrl_alt_del=1} in its Parsec config. */
    private void sendCtrlAltDel() {
        sendKey(PK_LCTRL, true);
        sendKey(PK_LALT,  true);
        sendKey(KeyMap.KEY_DELETE, true);
        sendKey(KeyMap.KEY_DELETE, false);
        sendKey(PK_LALT,  false);
        sendKey(PK_LCTRL, false);
    }

    private void sendKey(int parsecKey, boolean pressed) {
        if (parsec != null) {
            parsec.clientSendKeyboard(parsecKey, 0, pressed);
        }
    }

    /** Show/hide the soft keyboard. Focuses the hidden capture EditText so the
     *  IME has somewhere to send characters. */
    private void toggleKeyboard() {
        if (keyboardCapture == null) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm == null) return;
        boolean imeVisible = imeBar != null && imeBar.getVisibility() == View.VISIBLE;
        if (imeVisible) {
            imm.hideSoftInputFromWindow(keyboardCapture.getWindowToken(), 0);
        } else {
            keyboardCapture.setFocusable(true);
            keyboardCapture.setFocusableInTouchMode(true);
            keyboardCapture.requestFocus();
            imm.showSoftInput(keyboardCapture, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void buildKeyboardButton() {
        if (keyboardButton != null) return;
        keyboardButton = new ImageButton(this);
        keyboardButton.setImageResource(R.drawable.ic_keyboard);
        keyboardButton.setImageTintList(ColorStateList.valueOf(MaterialUi.color(this,
                com.google.android.material.R.attr.colorOnPrimaryContainer)));
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(MaterialUi.color(this,
                com.google.android.material.R.attr.colorPrimaryContainer));
        keyboardButton.setBackground(bg);
        keyboardButton.setOnClickListener(v -> toggleKeyboard());

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(44), dp(44),
                Gravity.BOTTOM | Gravity.END);
        lp.bottomMargin = dp(16);
        lp.rightMargin = dp(16);
        root.addView(keyboardButton, lp);
        updateKeyboardButton();
    }

    private void updateKeyboardButton() {
        if (keyboardButton == null) return;
        keyboardButton.setVisibility(
                settings.showKeyboardButton() && controlsVisible()
                        ? View.VISIBLE : View.GONE);
    }

    /** Accessory bar that floats above the soft keyboard with Ctrl/Alt/⊞/Shift
     *  modifiers and Esc/Tab/arrows/Home/End/PgUp/PgDn/Ins/Del/F1–F12. */
    private void buildImeAccessoryBar() {
        if (imeBar != null) return;
        imeBar = new ImeAccessoryBar(this, new ImeAccessoryBar.Listener() {
            @Override public void onSpecialKey(int parsecKey) {
                sendWithAccessoryModifiers(parsecKey, false);
            }
            @Override public void onModifierTap(int parsecKey) {
                // Single-tap of a modifier fires a momentary press+release
                // (e.g. ⊞ alone opens Start menu).
                sendKey(parsecKey, true);
                sendKey(parsecKey, false);
            }
            @Override public void onModifiersChanged(int modBitmask) { /* state only */ }
        });
        imeBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        root.addView(imeBar, lp);

        // Track the IME's bottom inset using the modern API. The lambda is
        // invoked every time the IME shows/hides so we can position the bar
        // immediately above it and trim the desktop letterbox to share the
        // remaining vertical space with the keyboard.
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int imeBottom = 0;
            int navBottom = 0;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                imeBottom = insets.getInsets(WindowInsets.Type.ime()).bottom;
                navBottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            }
            Log.d("ParsecIME", "onApplyWindowInsets imeBottom=" + imeBottom
                    + " navBottom=" + navBottom);
            applyCutoutInsets(insets);
            onImeInsetChanged(imeBottom);
            return insets;
        });
        // Request the listener fire now to pick up an already-shown IME
        if (root.isAttachedToWindow()) root.requestApplyInsets();
    }

    /** Estimated height of the IME accessory bar (Ctrl/Alt/⊞/Shift + action row).
     *  Used directly instead of {@code imeBar.getHeight()} because the bar may
     *  not be laid out yet when the first IME-show inset arrives — reading 0
     *  would let the bar overlap the bottom of the desktop surface. */
    private int imeAccessoryHeightEstimatePx() {
        // 36dp pill button + 6dp top padding + 6dp bottom padding = 48dp
        return dp(48);
    }

    private void onImeInsetChanged(int imeBottomPx) {
        boolean imeVisible = !uiHidden && imeBottomPx > 0;
        int barH = imeAccessoryHeightEstimatePx();

        // Accessory bar sits directly above the IME.
        if (imeBar != null) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) imeBar.getLayoutParams();
            lp.bottomMargin = imeBottomPx;
            lp.height = barH;
            imeBar.setLayoutParams(lp);
            imeBar.setVisibility(imeVisible ? View.VISIBLE : View.GONE);
            imeAccessoryHeightPx = barH;
        }

        // Dynamic viewport: when the keyboard is open, absorb its height into
        // the host's existing letterbox space FIRST before shrinking the
        // surface. So on a foldable showing 16:9 content on a near-square
        // screen, the keyboard slides into the bottom letterbox and the
        // host content keeps its full size.
        if (surface != null) {
            FrameLayout.LayoutParams slp = (FrameLayout.LayoutParams) surface.getLayoutParams();
            if (slp != null) {
                int reservedBottom = imeVisible ? imeBottomPx + barH : 0;
                int letterboxBottom = computeBottomLetterboxPx();
                // If the IME + bar fit entirely inside the existing bottom
                // letterbox, leave the surface at full size (host content
                // unchanged). Otherwise shrink the surface so its bottom edge
                // sits exactly at the top of the accessory bar — the host
                // content is then re-fit by Parsec into the smaller surface.
                int targetBottomMargin = (reservedBottom > letterboxBottom)
                        ? reservedBottom : 0;
                if (slp.bottomMargin != targetBottomMargin) {
                    slp.bottomMargin = targetBottomMargin;
                    surface.setLayoutParams(slp);
                }
            }
        }

        // Lift the keyboard FAB above the accessory bar when the keyboard is
        // open.
        int liftBy = imeVisible ? imeBottomPx + barH + dp(8) : dp(16);
        if (keyboardButton != null) {
            FrameLayout.LayoutParams klp = (FrameLayout.LayoutParams) keyboardButton.getLayoutParams();
            klp.bottomMargin = liftBy;
            keyboardButton.setLayoutParams(klp);
        }

        // Mouse-button row: two modes.
        //  • Default (never dragged) — adjust its bottomMargin so it rides
        //    above the accessory bar when the IME opens.
        //  • User-positioned (dragged) — if the row would be covered by the
        //    IME, temporarily translate it just above the bar; restore the
        //    user's position when the IME closes.
        if (mouseButtonRow != null) {
            boolean userPositioned =
                    settings.mouseRowX() >= 0 && settings.mouseRowY() >= 0;
            if (!userPositioned) {
                FrameLayout.LayoutParams mlp = (FrameLayout.LayoutParams) mouseButtonRow.getLayoutParams();
                mlp.bottomMargin = liftBy;
                mouseButtonRow.setLayoutParams(mlp);
            } else if (imeVisible) {
                // The IME (+ accessory bar) occludes from the top of imeBar
                // downwards. If the row's bottom edge crosses that, slide it up.
                int rowH = mouseButtonRow.getHeight();
                int rootH = root.getHeight();
                float occlusionTop = rootH - imeBottomPx - barH;
                float currentY = mouseButtonRow.getY();
                if (currentY + rowH > occlusionTop) {
                    if (mouseRowImeBackupY == null) mouseRowImeBackupY = currentY;
                    float targetY = Math.max(0, occlusionTop - rowH - dp(8));
                    mouseButtonRow.setY(targetY);
                }
            } else if (mouseRowImeBackupY != null) {
                // IME closed — restore the user's drag position.
                mouseButtonRow.setY(mouseRowImeBackupY);
                mouseRowImeBackupY = null;
            }
        }
    }

    /** Compute the current bottom letterbox space (in pixels) inside the
     *  surface, based on the host aspect and the surface dimensions. */
    private int computeBottomLetterboxPx() {
        if (root == null) return 0;
        int sw = root.getWidth();
        int sh = root.getHeight();
        if (sw <= 0 || sh <= 0) return 0;
        int hostW = settings.hostWidth();
        int hostH = settings.hostHeight();
        if (hostW <= 0 || hostH <= 0) return 0;
        // Aspect-fit: host fills width OR height while preserving aspect.
        float hostAspect = (float) hostW / hostH;
        float screenAspect = (float) sw / sh;
        int renderedHeight;
        if (screenAspect > hostAspect) {
            // Screen wider than host → fills full height, side letterbox.
            renderedHeight = sh;
        } else {
            // Screen taller than host → fills full width, top+bottom letterbox.
            renderedHeight = Math.round(sw / hostAspect);
        }
        int totalLetterboxV = Math.max(0, sh - renderedHeight);
        // Symmetric — bottom half of the letterbox is what can absorb the IME.
        return totalLetterboxV / 2;
    }

    /** Cached display-cutout safe insets. Surface + root are deliberately
     *  NOT padded with these — the host frame should render edge-to-edge
     *  underneath any camera punch-out, matching how the host desktop fills
     *  a normal monitor. Only the floating overlay buttons add these to
     *  their own edge margins so they steer clear of the cutout. */
    private int cutoutSafeLeftPx = 0;
    private int cutoutSafeTopPx = 0;
    private int cutoutSafeRightPx = 0;
    private int cutoutSafeBottomPx = 0;

    private void applyCutoutInsets(WindowInsets insets) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return;
        android.view.DisplayCutout cutout = insets.getDisplayCutout();
        if (cutout == null) {
            cutoutSafeLeftPx = cutoutSafeTopPx = cutoutSafeRightPx = cutoutSafeBottomPx = 0;
        } else {
            cutoutSafeLeftPx   = cutout.getSafeInsetLeft();
            cutoutSafeTopPx    = cutout.getSafeInsetTop();
            cutoutSafeRightPx  = cutout.getSafeInsetRight();
            cutoutSafeBottomPx = cutout.getSafeInsetBottom();
        }
        // Surface fills the full root. Clear any padding a previous build set.
        if (root != null) root.setPadding(0, 0, 0, 0);
        // Re-apply button positions so they pick up the new safe-edge inset.
        applyCutoutToOverlayButtons();
    }

    /** Add the current cutout insets to each overlay button's edge margins so
     *  they stay clear of the punch-out without affecting the GL surface. */
    private void applyCutoutToOverlayButtons() {
        if (keyboardButton != null) {
            FrameLayout.LayoutParams klp = (FrameLayout.LayoutParams) keyboardButton.getLayoutParams();
            klp.rightMargin = dp(16) + cutoutSafeRightPx;
            keyboardButton.setLayoutParams(klp);
        }
        // FAB drag bounds and mouse-button row are updated in their own paths;
        // the FAB uses raw setX/setY so it just needs the right viewport size,
        // which the layout listener already provides.
    }

    private View makeCursor() {
        View v = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0x80FFFFFF);
        g.setStroke(dp(2), getResources().getColor(R.color.opAccent));
        v.setBackground(g);
        return v;
    }

    private int cursorSizePx() {
        // dp(18) baseline, scaled by user cursorScale setting (default 1.0)
        return Math.max(dp(8), Math.round(dp(18) * settings.cursorScale()));
    }

    /** Apply the user's orientation preference (auto / landscape / portrait)
     *  via setRequestedOrientation. Re-callable from Settings → applies live. */
    private void applyOrientationFromSettings() {
        String mode = settings.orientation();
        int orient;
        switch (mode) {
            case Settings.ORIENT_LANDSCAPE:
                orient = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE; break;
            case Settings.ORIENT_PORTRAIT:
                orient = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT; break;
            default:
                orient = ActivityInfo.SCREEN_ORIENTATION_FULL_USER; break;
        }
        setRequestedOrientation(orient);
    }

    /** Single choke point for clientConnect so the user's Settings
     *  (software-decode + requested host resolution/refresh) are applied
     *  consistently on the initial connect, retries, and reconnects. */
    private int connectWithConfig(Parsec p, String sessionId, String peerId) {
        int decoder=settings.decoderSoftwareFlag();
        forcedSoftware=decoder!=0;
        return p.clientConnect(sessionId, peerId,
                decoder,
                settings.configResolutionX(),
                settings.configResolutionY(),
                settings.configRefreshRate());
    }

    private void applySettingsToSurface() {
        if (surface == null) return;
        syncStreamWifi();
        surface.setLowLatency(settings.lowLatency());
        surface.setTrackpadMode(settings.isTouchpadMode());
        surface.setSensitivity(settings.mouseSensitivity());
        surface.setScrollSensitivity(settings.scrollSensitivity());
        surface.setHostDimensions(settings.hostWidth(), settings.hostHeight());
        if (cursorView != null) {
            int sz = cursorSizePx();
            ViewGroup.LayoutParams lp = cursorView.getLayoutParams();
            if (lp != null) {
                lp.width = sz; lp.height = sz;
                cursorView.setLayoutParams(lp);
            }
        }
        if (fab != null) fab.setVisible(controlsVisible());
        updateMouseButtonRow();
        updateKeyboardButton();
        // Re-apply orientation in case user changed it from the in-session
        // settings panel.
        applyOrientationFromSettings();
    }

    private void openSettings() {
        if (settingsOverlay != null) return;
        controller.release();
        gamepad.touch.release();
        if (dualSense != null) dualSense.suspendInput(true);
        settingsOverlay = SettingsPanel.build(this, settings, this::closeSettings);
        root.addView(settingsOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void closeSettings() {
        if (settingsOverlay != null) {
            boolean editing=settingsOverlay instanceof KbmPanel;
            ConsoleUi.depart(root,settingsOverlay);
            settingsOverlay = null;
            if (surface!=null) surface.recoverVideo();
            updateLink();
            if(editing)return;
            applySettingsToSurface();
            syncStatsHud(); // user may have toggled Show Performance Stats
        }
    }

    private void applyImmersive() {
        Window window = getWindow();
        // Edge-to-edge: extend the layout under system bars (does NOT relocate
        // the window — leaves the Material3 NoActionBar theme to handle bounds).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            window.setAttributes(lp);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
            window.getDecorView();
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.systemBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        }
        if (root != null) {
            root.setFitsSystemWindows(false);
            // Insets listener intentionally NOT set here: buildImeAccessoryBar
            // installs its own listener that tracks IME state. Re-applying
            // immersive on onResume must not overwrite it.
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void clearEdgeDown() {
        if (edgeDown != null) edgeDown.recycle();
        edgeDown = null;
    }

    // In immersive mode the Portal can deliver an entire edge swipe as touch
    // instead of Back. Delay that first touch so revealing controls cannot click
    // or drag on the host. Pass taps, vertical strokes and multi-touch through.
    private boolean revealFromEdge(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            clearEdgeDown();
            if (ev.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER) return false;
            if (Math.min(ev.getX(), root.getWidth() - ev.getX()) > dp(18)) return false;
            edgeDown = MotionEvent.obtain(ev);
            return true;
        }
        if (edgeDown == null) return false;
        if (action == MotionEvent.ACTION_CANCEL) {
            // Android took the gesture and will invoke its own Back callback.
            clearEdgeDown();
            return true;
        }
        float dx = (ev.getX() - edgeDown.getX()) * (edgeDown.getX() < root.getWidth()/2f ? 1 : -1);
        float dy = Math.abs(ev.getY() - edgeDown.getY());
        if (action == MotionEvent.ACTION_UP && dx >= dp(36) && dx > dy) {
            revealSessionUi();
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE && (dy < dp(10) || dx > dy)) return true;
        super.dispatchTouchEvent(edgeDown);
        clearEdgeDown();
        return false;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (uiHidden && !menuOpen() && revealFromEdge(ev)) return true;
        // 4-finger tap recovery: if any single gesture reaches 4 simultaneous
        // pointers, snap the FAB and mouse-button row back to their default
        // positions so the user can recover from accidentally dragging them
        // offscreen.
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                gestureMaxPointerCount = 1;
                gestureStartMs = System.currentTimeMillis();
                break;
            case MotionEvent.ACTION_POINTER_DOWN: {
                int pc = ev.getPointerCount();
                if (pc > gestureMaxPointerCount) gestureMaxPointerCount = pc;
                if (gestureMaxPointerCount >= 4
                        && System.currentTimeMillis() - gestureStartMs < FOUR_FINGER_TAP_WINDOW_MS) {
                    triggerOverlayReset();
                    // Reset only once per gesture
                    gestureMaxPointerCount = 0;
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                gestureMaxPointerCount = 0;
                break;
        }
        return super.dispatchTouchEvent(ev);
    }

    /** Recovery hatch invoked by a 4-finger tap. Snaps overlays back to their
     *  default positions and clears any saved drag location, so a user who
     *  has dragged the mouse row or FAB offscreen can get them back. */
    private void triggerOverlayReset() {
        revealSessionUi();
        if (fab != null) fab.resetPosition();
        if (mouseButtonRow != null) {
            settings.resetMouseRowPosition();
            mouseRowImeBackupY = null;
            // Clear drag translation so the LayoutParams gravity takes over again.
            mouseButtonRow.setTranslationX(0);
            mouseButtonRow.setTranslationY(0);
            FrameLayout.LayoutParams mlp = (FrameLayout.LayoutParams) mouseButtonRow.getLayoutParams();
            mlp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            mlp.bottomMargin = dp(16);
            mouseButtonRow.setLayoutParams(mlp);
        }
        Toast.makeText(this, "Controls reset", Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyImmersive();
        // A fold/unfold can drop touch events mid-gesture and shrinks/expands
        // the viewport, which can leave overlays offscreen and host input
        // state stuck. Re-fit everything once the new layout pass has run.
        root.post(this::recoverFromConfigurationChange);
    }

    /** Run after a fold/unfold (or other config change) once the layout pass
     *  has produced new dimensions. Re-centers the desktop view, releases any
     *  phantom input state, and re-clamps overlays so the user can't lose them
     *  by folding around them. */
    private void recoverFromConfigurationChange() {
        // FIRST: clear any stale layout state (e.g. surface bottomMargin from a
        // pre-fold IME-open scenario) so the surface re-occupies the full root.
        // This must happen BEFORE the GL onSurfaceChanged callback fires, so
        // the host frame is centered against the correct viewport.
        if (surface != null) {
            FrameLayout.LayoutParams slp = (FrameLayout.LayoutParams) surface.getLayoutParams();
            if (slp != null && slp.bottomMargin != 0) {
                slp.bottomMargin = 0;
                surface.setLayoutParams(slp);
            }
            surface.requestLayout();
        }
        // Release any locked/armed modifiers — the host may not have received
        // the matching release events if the gesture was interrupted by fold.
        if (imeBar != null) imeBar.clearLatchedModifiers();
        heldButtonCount = 0;
        // Re-clamp user-positioned mouse-button row so it can't drift offscreen.
        reclampMouseRow();
        // After the next layout pass, reset touch state & cursor against the
        // freshly-laid-out surface dimensions.
        root.post(() -> {
            if (surface != null) surface.resetTouchState();
        });
    }

    /** If the mouse-button row has a saved drag position, clamp it to the
     *  current viewport bounds. Folding from large→small screen can leave the
     *  saved coords entirely offscreen. */
    private void reclampMouseRow() {
        if (mouseButtonRow == null) return;
        float sx = settings.mouseRowX();
        float sy = settings.mouseRowY();
        if (sx < 0 || sy < 0) return; // never dragged
        int rw = root.getWidth();
        int rh = root.getHeight();
        int rowW = mouseButtonRow.getWidth();
        int rowH = mouseButtonRow.getHeight();
        if (rw <= 0 || rh <= 0 || rowW <= 0 || rowH <= 0) return;
        // If the row would be more than half offscreen, snap it back to the
        // default bottom-center placement and forget the saved position.
        float maxX = Math.max(0, rw - rowW);
        float maxY = Math.max(0, rh - rowH);
        boolean wayOff = sx > rw - rowW / 2f || sy > rh - rowH / 2f
                || sx + rowW / 2f < 0 || sy + rowH / 2f < 0;
        if (wayOff) {
            settings.resetMouseRowPosition();
            mouseRowImeBackupY = null;
            mouseButtonRow.setTranslationX(0);
            mouseButtonRow.setTranslationY(0);
            FrameLayout.LayoutParams mlp = (FrameLayout.LayoutParams) mouseButtonRow.getLayoutParams();
            mlp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            mlp.bottomMargin = dp(16);
            mouseButtonRow.setLayoutParams(mlp);
            return;
        }
        float cx = Math.min(Math.max(0, sx), maxX);
        float cy = Math.min(Math.max(0, sy), maxY);
        if (cx != sx || cy != sy) settings.mouseRowPosition(cx, cy);
        mouseButtonRow.setX(cx);
        mouseButtonRow.setY(cy);
    }

    @Override
    protected void onPause() {
        clearEdgeDown();
        resumed = false;
        if(menuOpen())fab.hideMenu();
        if (playback != null) { playback.close(); playback = null; }
        if(isFinishing() || pairPrompt!=null)stopLink();
        else if(dualSense!=null)dualSense.suspendInput(true);
        if (surface != null) surface.onPause();
        heldButtonCount = 0;
        // Release any held physical-gamepad inputs so the host doesn't see a
        // stuck button while we're backgrounded.
        gamepad.neutral();
        controller.stop();
        // Pause the watchdog while backgrounded; checking a dead session over
        // and over while the OS has the network paused is pointless.
        stopHealthWatchdog();
        stopIoPump();
        super.onPause();
    }

    @Override
    protected void onStop() {
        healthHandler.removeCallbacks(launchTimeout);
        launchPending=launchSent=null;
        stopLink();
        gamepad.disconnect();
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (playback == null) playback = new PortalPlayback(this);
        controller.start(this);
        if (surface != null) surface.onResume();
        applyImmersive();
        if (parsec != null) {
            startHealthWatchdog();
            startIoPump();
        } else {
            advanceConnection();
        }
    }

    @Override public void finish(){
        super.finish();
        overridePendingTransition(R.anim.stream_return,R.anim.stream_leave);
    }

    @Override
    protected void onDestroy() {
        resumed = false;
        if (unregisterMenu != null) unregisterMenu.run();
        if (unregisterReveal != null) unregisterReveal.run();
        stopHealthWatchdog();
        stopIoPump();
        controller.release();
        root.removeCallbacks(stickFrame);
        if (parsec != null) retireSession(0);
        if (!retiring && surface != null) surface.shutdown();
        if (pendingClient != null) dispose(pendingClient);
        pendingClient = null;
        connection = null;
        // A connect already inside the SDK owns its handle until it returns.
        // Its completion will enqueue cleanup and shut down the worker.
        if (!connecting && !retiring) connector.shutdown();
        super.onDestroy();
    }
}
