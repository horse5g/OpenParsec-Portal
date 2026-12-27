package com.example.parsecdemo;

import android.content.Context;
import android.content.ContentResolver;
import android.database.ContentObserver;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.util.Log;

import java.util.Locale;

/** Applies Portal Tools preferences to this stream even without a privileged route helper. */
final class PortalPlayback extends AudioDeviceCallback {
    static { System.loadLibrary("parsec-bindings"); }
    private static final Uri SETTINGS = Uri.parse("content://com.psportal.tools.audio/settings");
    private static final String TAG = "PortalPlayback";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ContentResolver resolver;
    private final AudioManager audio;
    private final Bundle token = new Bundle();
    private boolean closed, registered;
    private boolean automatic = true;
    private int level = 64;
    private int lastPort = -1, lastLevel = -1;
    private final ContentObserver observer = new ContentObserver(main) {
        @Override public void onChange(boolean self) { read(); }
    };

    PortalPlayback(Context c) {
        resolver = c.getContentResolver();
        audio = c.getSystemService(AudioManager.class);
        token.putBinder("stream",new Binder());
        try {
            resolver.registerContentObserver(SETTINGS,false,observer);
            registered=true;
        } catch (RuntimeException ignored) { /* Portal Tools is optional. */ }
        audio.registerAudioDeviceCallback(this,main);
        read();
    }

    private void read() {
        if (closed) return;
        try {
            Bundle b = resolver.call(SETTINGS,"listen",null,token);
            if (b != null) {
                automatic = b.getBoolean("automatic",true);
                level = Math.max(0,Math.min(64,b.getInt("level",64)));
            }
        } catch (RuntimeException unavailable) {
            Log.i(TAG,"No Portal Tools preferences. Keeping local settings.");
        }
        apply();
    }

    static int preferred(AudioManager audio) {
        int usb=0;
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            switch (d.getType()) {
                case AudioDeviceInfo.TYPE_WIRED_HEADSET:
                case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
                    return d.getId();
                case AudioDeviceInfo.TYPE_USB_HEADSET:
                case AudioDeviceInfo.TYPE_USB_DEVICE:
                case AudioDeviceInfo.TYPE_USB_ACCESSORY:
                    String name = d.getProductName().toString().toLowerCase(Locale.ROOT);
                    if (!name.contains("wireless controller") && !name.contains("playstation link adapter"))
                        usb=Math.max(usb,d.getId());
                    break;
            }
        }
        return usb;
    }

    private void apply() {
        if (closed) return;
        int port = automatic ? preferred(audio) : 0;
        if (port==lastPort && level==lastLevel) return;
        configure(port,level);
        lastPort=port;
        lastLevel=level;
        Log.i(TAG,"Requested port="+port+" level="+level);
    }
    @Override public void onAudioDevicesAdded(AudioDeviceInfo[] devices) { apply(); }
    @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] devices) { apply(); }

    void close() {
        closed=true;
        audio.unregisterAudioDeviceCallback(this);
        if (registered) resolver.unregisterContentObserver(observer);
        try { resolver.call(SETTINGS,"stop",null,token); } catch (RuntimeException ignored) {}
    }
    static native void configure(int port,int level);
    static native int[] silentProbe(boolean recovery);
    static native boolean delayProbe();
    static native int[] gapProbe();
}
