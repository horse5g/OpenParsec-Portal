package com.example.parsecdemo;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.util.Log;

/** Only a Wi-Fi latency request. Never changes networks or holds a CPU lock. */
final class StreamWifi {
    private WifiManager.WifiLock lock;

    void update(Context context, boolean active) {
        if (!active) {
            release();
            return;
        }
        if (lock != null || Build.VERSION.SDK_INT < 29) return;
        WifiManager wifi = context.getApplicationContext().getSystemService(WifiManager.class);
        if (wifi == null) return;
        try {
            WifiManager.WifiLock request = wifi.createWifiLock(
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "OpenParsec:Stream");
            request.setReferenceCounted(false);
            request.acquire();
            if (request.isHeld()) lock=request;
        } catch (RuntimeException denied) {
            Log.w("PortalTiming","Wi-Fi latency request unavailable");
        }
    }

    boolean held() { return lock != null && lock.isHeld(); }

    void release() {
        if (lock == null) return;
        try {
            if (lock.isHeld()) lock.release();
        } catch (RuntimeException ignored) {
            Log.w("PortalTiming","Wi-Fi request no longer available");
        } finally { lock=null; }
    }
}
