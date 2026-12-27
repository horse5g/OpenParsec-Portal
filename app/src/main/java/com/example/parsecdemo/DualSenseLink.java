package com.example.parsecdemo;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import android.util.Log;
import java.io.*;
import java.net.*;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.*;

/** One foreground Wi-Fi session. The host never needs ADB or a listening LAN port. */
final class DualSenseLink {
    static final int PORT = 48627;
    private static final String NODE = "/dev/dualsense";
    private static final String TAG = "PortalDualSense";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object HID = new Object();
    interface Listener { void changed(boolean connected, String message, String code); }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("dualsense", Context.MODE_PRIVATE);
    }
    static boolean enabled(Context c) {
        SharedPreferences p = prefs(c);
        return p.contains("host") && p.getBoolean("enabled", false);
    }
    static boolean available() {
        File f = new File(NODE);
        return Build.DEVICE.equals("bengal_515") && f.canRead() && f.canWrite();
    }
    static InetAddress address() throws IOException {
        NetworkInterface wifi = NetworkInterface.getByName("wlan0");
        if (wifi != null) for (InetAddress a : Collections.list(wifi.getInetAddresses()))
            if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a;
        throw new IOException("Connect to a private Wi-Fi network");
    }

    private final SharedPreferences settings;
    private final Listener listener;
    private final Runnable micButton;
    private final boolean pairing;
    private final CountDownLatch accepted = new CountDownLatch(1);
    private final Thread thread;
    private volatile boolean closed;
    private volatile boolean suspended;
    private volatile ServerSocket server;
    private volatile SSLSocket peer;

    DualSenseLink(Context c, boolean pairing, Listener listener) {
        this(c,pairing,listener,null);
    }
    DualSenseLink(Context c,boolean pairing,Listener listener,Runnable micButton) {
        this.micButton=micButton;
        this.settings = prefs(c);
        this.pairing = pairing;
        this.listener = listener;
        thread = new Thread(this::run, "DualSenseLink");
        thread.start();
    }

    void confirm() { accepted.countDown(); }
    void suspendInput(boolean pause) { suspended=pause; }
    void close() {
        closed = true;
        accepted.countDown();
        thread.interrupt();
        closeSocket(server);
        // Conscrypt sends close_notify over the network, even on Activity.onPause.
        SSLSocket client = peer;
        if (client != null) new Thread(() -> closeSocket(client), "DualSenseClose").start();
    }

    private static void closeSocket(Closeable c) {
        if (c != null) try { c.close(); } catch (IOException ignored) {}
    }
    private void notifyUi(boolean up, String text, String code) {
        MAIN.post(() -> { if (!closed) listener.changed(up, text, code); });
    }

    private void run() {
        try {
            SSLContext context = DualSenseTls.context(settings.getString("host", ""), pairing);
            InetAddress wifi = address();
            try (SSLServerSocket s = (SSLServerSocket) context.getServerSocketFactory().createServerSocket()) {
                server = s;
                if (closed) return;
                s.setReuseAddress(true);
                s.setNeedClientAuth(true);
                s.bind(new InetSocketAddress(wifi, PORT), 1);
                String waiting = "Waiting for PC at " + wifi.getHostAddress();
                while (!closed) {
                    notifyUi(false, waiting, null);
                    try (SSLSocket connection = (SSLSocket) s.accept()) {
                        peer = connection;
                        if (closed) return;
                        connection.setTcpNoDelay(true);
                        connection.setSoTimeout(3500);
                        connection.startHandshake();
                        DataInputStream in = new DataInputStream(connection.getInputStream());
                        DataOutputStream out = new DataOutputStream(connection.getOutputStream());
                        out.writeInt(0x4f504431); // OPD1
                        out.writeBoolean(pairing);
                        if (pairing) {
                            SSLSession session = connection.getSession();
                            byte[] pc = session.getPeerCertificates()[0].getEncoded();
                            String code = DualSenseTls.digest(session.getLocalCertificates()[0].getEncoded(), pc);
                            notifyUi(false, "Confirm only if your PC shows the same code",
                                    code.substring(0, 4) + " " + code.substring(4, 8) + " " + code.substring(8, 12));
                            connection.setSoTimeout(60000);
                            if (in.read() != 1 || !accepted.await(60, TimeUnit.SECONDS) || closed)
                                throw new IOException("Pairing interrupted");
                            settings.edit().putString("host", DualSenseTls.digest(pc)).putBoolean("enabled", true).apply();
                            out.write(1);
                            notifyUi(false, "Paired", null);
                            return;
                        }
                        if (in.read() != 1) throw new IOException("PC driver unavailable");
                        synchronized (HID) {
                            if (!closed) stream(connection, in, out);
                        }
                    } catch (Exception e) {
                        if (closed) return;
                        Log.i(TAG, "Disconnected: " + e);
                        if (pairing && peer != null) {
                            notifyUi(false, "Pairing failed. Try again.", null);
                            return;
                        }
                        notifyUi(false, available() ? "PC disconnected" : "Controller unavailable", null);
                        Thread.sleep(400);
                    } finally { peer = null; }
                }
            }
        } catch (Exception e) {
            if (!closed) {
                Log.w(TAG, "Cannot open link", e);
                notifyUi(false, "Link unavailable. Check Wi-Fi and reopen.", null);
            }
        }
    }

    private static void write(FileDescriptor fd, byte[] data) throws Exception {
        if (Os.write(fd, data, 0, data.length) != data.length) throw new IOException("Short HID write");
    }

    private void stream(SSLSocket socket, DataInputStream in, OutputStream out) throws Exception {
        if (!available()) throw new IOException("No controller access");
        socket.setSoTimeout(3000);
        FileDescriptor fd = Os.open(NODE, OsConstants.O_RDWR | OsConstants.O_NONBLOCK | OsConstants.O_CLOEXEC, 0);
        Object effects = new Object();
        DualSenseReports.Input input=new DualSenseReports.Input(android.os.SystemClock.elapsedRealtime());
        Thread reader = new Thread(() -> {
            byte[] frame = new byte[DualSenseReports.OUTPUT];
            try {
                while (!closed) {
                    in.readFully(frame);
                    if (closed) break;
                    if (frame[0] == 0) continue; // heartbeat
                    byte[] report = DualSenseReports.triggers(frame);
                    if (report == null) throw new IOException("Bad feedback frame");
                    synchronized (effects) {
                        if (!suspended && !input.holding && !closed) write(fd, report);
                    }
                }
            } catch (Exception e) {
                if (!closed) Log.i(TAG, "Feedback ended: " + e);
            } finally {
                try { write(fd, DualSenseReports.off()); }
                catch (Exception e) { Log.w(TAG, "Unable to reset triggers", e); }
                closeSocket(socket);
            }
        }, "DualSenseEffects");
        try {
            reader.start();
            notifyUi(true, "DualSense connected", null);
            StructPollfd p = new StructPollfd();
            p.fd = fd;
            p.events = (short) OsConstants.POLLIN;
            StructPollfd[] poll = {p};
            byte[] data = new byte[DualSenseReports.INPUT];
            DualSenseReports.Mic mic=new DualSenseReports.Mic();
            while (!closed && !socket.isClosed()) {
                int count=0;
                try {
                    if (Os.poll(poll, 100)>0) {
                        if ((p.revents & (OsConstants.POLLHUP|OsConstants.POLLERR|OsConstants.POLLNVAL))!=0)
                            throw new IOException("Controller removed");
                        if ((p.revents & OsConstants.POLLIN)!=0)
                            count=Os.read(fd,data,0,data.length);
                    }
                } catch (android.system.ErrnoException e) {
                    if (e.errno!=OsConstants.EAGAIN && e.errno!=OsConstants.EINTR) throw e;
                }
                if(micButton!=null && mic.consume(data,count))
                    MAIN.post(()->{ if(!closed && peer==socket)micButton.run(); });
                boolean wasHolding=input.holding;
                byte[] next=input.next(android.os.SystemClock.elapsedRealtime(),suspended,data,count);
                if (!wasHolding && input.holding) {
                    synchronized (effects) { write(fd,DualSenseReports.off()); }
                }
                if (next!=null) out.write(next);
            }
        } finally {
            closeSocket(socket);
            while (reader.isAlive()) {
                try { reader.join(); } catch (InterruptedException ignored) {}
            }
            Os.close(fd);
        }
    }
}
