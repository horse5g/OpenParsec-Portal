package parsec.bindings;

public class Parsec {
    static {
        System.loadLibrary("parsec-bindings");
        cacheFields();
    }

    // ParsecStatus
    public int PARSEC_OK = 0;

    // ParsecMouseButton
    public int MOUSE_L = 1;
    public int MOUSE_MIDDLE = 2;
    public int MOUSE_R = 3;

    private static native void cacheFields();
    private long parsec; // Parsec *
    private long aaudio; // struct aaudio *

    public native void setLogCallback();
    public native void init();
    public native void destroy();
    /** Connect with explicit client config. decoderSoftware forces software
     *  decode; resolutionX/Y + refreshRate request a host resolution (only
     *  honored when this client is the owner's first connection — i.e. you're
     *  streaming your own PC). Pass 0 for resolution/refresh to leave the host
     *  untouched. */
    public native int clientConnect(String sessionID, String peerID,
                                    int decoderSoftware,
                                    int resolutionX, int resolutionY, int refreshRate);
    public native void clientPollAudio();
    public native void clientAudioDelay(int millis);
    public native void clientDestroy();
    public native void clientSetDimensions(int x, int y);
    private native int clientGLRenderStatus();
    private volatile long renderProgress, renderErrors;

    /** Only the render thread writes this counter. A repeated frame (SDK
     *  warning) still means the renderer responded normally. */
    public boolean clientGLRenderFrame() {
        int status = clientGLRenderStatus();
        if (status >= 0) renderProgress++;
        else renderErrors++;
        return status == 0;
    }

    public long renderErrors() { return renderErrors; }
    public long renderProgress() { return renderProgress; }
    public native void clientGLDestroy();
    public native int clientSendMouseMotion(boolean relative, int x, int y);
    public native int clientSendMouseButton(int button, boolean pressed);
    public native int clientSendMouseWheel(int x, int y);
    public native int clientSendKeyboard(int keyCode, int keyMod, boolean pressed);
    public native int clientSendGamepadButton(int gamepadID, int button, boolean pressed);
    public native int clientSendGamepadAxis(int gamepadID, int axis, int value);
    public native int clientSendGamepadUnplug(int gamepadID);
    /** SDK status, with a live transport failure reported as NETWORK_ERR_INTERRUPTED. */
    public native int clientConnectionStatus();

    // ---- Stats overlay metrics ----
    public native float clientGetDecodeLatency();   // ms
    public native float clientGetNetworkLatency();  // ms (round-trip)
    public native float clientGetEncodeLatency();   // ms
    public native boolean clientDecoderFellBack();  // true if SW-decode fallback occurred

    // ---- Client event pump (one session reader) ----
    /** Drain pending client events (cursor mode, rumble, host user-data). */
    public native void clientPollEvents();
    /** True when the host has requested relative (pointer-lock / FPS) mouse mode. */
    public native boolean clientGetCursorRelative();
    /** Packed (motorBig<<8 | motorSmall) if a new rumble is pending, else -1. */
    public native int clientPollRumble();
    public native boolean clientRumblePending();
    public native boolean clientMetrics(float[] metrics);
    public native boolean clientAudioStats(long[] stats);
    /** Latest host user-data (clipboard) text, or null. Clears on read. */
    public native String clientPollClipboard();
    /** Send a user-defined message to the host (used for clipboard, id=1). */
    public native int clientSendUserData(int id, String text);

    /** User-data message id used for clipboard interop (best-effort). */
    public static final int CLIPBOARD_MSG_ID = 1;

    // ParsecGamepadButton
    public static final int GAMEPAD_BUTTON_A          = 0;
    public static final int GAMEPAD_BUTTON_B          = 1;
    public static final int GAMEPAD_BUTTON_X          = 2;
    public static final int GAMEPAD_BUTTON_Y          = 3;
    public static final int GAMEPAD_BUTTON_BACK       = 4;
    public static final int GAMEPAD_BUTTON_GUIDE      = 5;
    public static final int GAMEPAD_BUTTON_START      = 6;
    public static final int GAMEPAD_BUTTON_LSTICK     = 7;
    public static final int GAMEPAD_BUTTON_RSTICK     = 8;
    public static final int GAMEPAD_BUTTON_LSHOULDER  = 9;
    public static final int GAMEPAD_BUTTON_RSHOULDER  = 10;
    public static final int GAMEPAD_BUTTON_DPAD_UP    = 11;
    public static final int GAMEPAD_BUTTON_DPAD_DOWN  = 12;
    public static final int GAMEPAD_BUTTON_DPAD_LEFT  = 13;
    public static final int GAMEPAD_BUTTON_DPAD_RIGHT = 14;

    // ParsecGamepadAxis
    public static final int GAMEPAD_AXIS_LX       = 0;
    public static final int GAMEPAD_AXIS_LY       = 1;
    public static final int GAMEPAD_AXIS_RX       = 2;
    public static final int GAMEPAD_AXIS_RY       = 3;
    public static final int GAMEPAD_AXIS_TRIGGERL = 4;
    public static final int GAMEPAD_AXIS_TRIGGERR = 5;
}
