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

    static boolean permitted(Context context,String peerId) {
        SharedPreferences p=prefs(context);
        return enabled(context) && (!p.contains("peer") || p.getString("peer","").equals(peerId));
    }
    static boolean canOffer(Context context) {
        SharedPreferences p=prefs(context);
        return !p.contains("host") && p.getBoolean("discover",true) && available();
    }
    private final Context context;
    private final String streamPeer;
    private volatile PortalDiscovery discovery;
    final HostExtras extras=new HostExtras();
    private final SharedPreferences settings;
    private final Listener listener;
    private final Runnable micButton;
    private final boolean pairing;
    private final CountDownLatch accepted = new CountDownLatch(1);
    private final Thread thread;
    private volatile boolean closed;
    private boolean awaitingApproval;
    private volatile boolean reconnecting;
    void allowReconnect() { reconnecting=true; }
    private volatile boolean suspended;
    private volatile int requested=DualSenseReports.ATTACHED, confirmed;

    void disconnectPad(boolean detached) {
        requested=detached?DualSenseReports.DETACHED:DualSenseReports.ATTACHED;
    }
    boolean supportsDisconnect() { return confirmed!=0; }
    private boolean paused() {
        return suspended || requested==DualSenseReports.DETACHED || confirmed==DualSenseReports.DETACHED;
    }
    private volatile ServerSocket server;
    private volatile SSLSocket peer;

    DualSenseLink(Context c, boolean pairing, Listener listener) {
        this(c,pairing,listener,null);
    }
    DualSenseLink(Context c,boolean pairing,Listener listener,Runnable micButton) {
        this(c,pairing,listener,micButton,null);
    }
    DualSenseLink(Context c,boolean pairing,Listener listener,Runnable micButton,String streamPeer) {
        this.context=c.getApplicationContext();
        this.streamPeer=streamPeer;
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
        closeSocket(server);
        closeSocketDiscovery();
        // Give the single writer one poll interval to send the terminal PAD
        // control. Bound a stalled handshake/write without blocking the UI.
        SSLSocket client=peer;
        if(client!=null) MAIN.postDelayed(()->{
            if(!client.isClosed())new Thread(()->closeSocket(client),"DualSenseClose").start();
        },350);
        if(client==null || pairing)thread.interrupt();
    }

    private static void closeSocket(Closeable c) {
        if (c != null) try { c.close(); } catch (IOException ignored) {}
    }
    private void notifyUi(boolean up, String text, String code) {
        MAIN.post(() -> { if (!closed) listener.changed(up, text, code); });
    }

    private void closeSocketDiscovery() {
        PortalDiscovery d=discovery;
        if(d!=null)d.close();
    }

    private void run() {
        try {
            SSLContext tls = DualSenseTls.context(settings.getString("host", ""), pairing);
            InetAddress wifi = address();
            try (SSLServerSocket s = (SSLServerSocket) tls.getServerSocketFactory().createServerSocket()) {
                server = s;
                if (closed) return;
                s.setReuseAddress(true);
                s.setNeedClientAuth(true);
                s.bind(new InetSocketAddress(wifi, PORT), 1);
                String waiting = "Waiting for PC at " + wifi.getHostAddress();
                long end=android.os.SystemClock.elapsedRealtime()+120000;
                while (!closed) {
                    if(!pairing) end=android.os.SystemClock.elapsedRealtime()+120000;
                    if(pairing && streamPeer!=null) {
                        long left=end-android.os.SystemClock.elapsedRealtime();
                        if(left<=0)return;
                        s.setSoTimeout((int)left);
                    }
                    discovery=new PortalDiscovery(context,wifi,pairing,end);
                    if(closed)return;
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
                        // Older helpers treat any value except 1 as a controller session.
                        out.writeByte(pairing?1:streamPeer!=null?2:0);
                        if (pairing) {
                            SSLSession session = connection.getSession();
                            byte[] pc = session.getPeerCertificates()[0].getEncoded();
                            String code = DualSenseTls.digest(session.getLocalCertificates()[0].getEncoded(), pc);
                            connection.setSoTimeout(60000);
                            if(streamPeer!=null && in.read()!=1)throw new IOException("PC declined");
                            awaitingApproval=true;
                            notifyUi(false, "Confirm only if your PC shows the same code",
                                    code.substring(0, 4) + " " + code.substring(4, 8) + " " + code.substring(8, 12));
                            if ((streamPeer==null && in.read()!=1) || !accepted.await(60, TimeUnit.SECONDS) || closed)
                                throw new IOException("Pairing interrupted");
                            SharedPreferences.Editor edit=settings.edit().putString("host", DualSenseTls.digest(pc))
                                    .putBoolean("enabled", true);
                            HomeLibrary.reset(edit);
                            edit.remove("wakePeer").remove("wakeMac").remove("wakeIp");
                            if(streamPeer==null)edit.remove("peer");
                            else edit.putString("peer",streamPeer);
                            if(closed || !edit.commit())throw new IOException("Pairing not saved");
                            out.write(1);
                            notifyUi(false, "Paired", null);
                            return;
                        }
                        if (in.read() != 1) throw new IOException("PC driver unavailable");
                        closeSocketDiscovery();
                        synchronized (HID) {
                            if (!closed) stream(connection, in, out);
                        }
                    } catch (Exception e) {
                        if (closed) return;
                        Log.i(TAG, "Disconnected: " + e);
                        if(pairing && streamPeer!=null && peer==null && e instanceof SocketTimeoutException)return;
                        if (pairing && peer != null && (streamPeer==null || awaitingApproval)) {
                            notifyUi(false, "Pairing failed. Try again.", null);
                            return;
                        }
                        notifyUi(false, available() ? "PC disconnected" : "Controller unavailable", null);
                        Thread.sleep(400);
                    } finally { closeSocketDiscovery(); peer = null; }
                }
            }
        } catch (Exception e) {
            if (!closed) {
                Log.w(TAG, "Cannot open link", e);
                notifyUi(false, "Link unavailable. Check Wi-Fi and reopen.", null);
            }
        } finally { closeSocketDiscovery(); }
    }

    private static void write(FileDescriptor fd, byte[] data) throws Exception {
        if (Os.write(fd, data, 0, data.length) != data.length) throw new IOException("Short HID write");
    }

    // HID can disappear independently of the paired network session, e.g.
    // when a charger is attached. Only the input thread opens or retires fds.
    private static final class PadDevice {
        final StructPollfd p=new StructPollfd();
        final StructPollfd[] poll={p};
        long retryAt, lastReport;

        synchronized void effect(byte[] report) {
            if(p.fd==null)return;
            try { write(p.fd,report); }
            catch(Exception e) { Log.d(TAG,"HID output unavailable",e); }
        }

        synchronized void drop() {
            if(p.fd==null)return;
            effect(DualSenseReports.off());
            try { Os.close(p.fd); } catch(android.system.ErrnoException ignored) {}
            p.fd=null;
        }

        int read(byte[] data,boolean idle) throws InterruptedException {
            long now=android.os.SystemClock.elapsedRealtime();
            try {
                if(p.fd==null) {
                    if(now<retryAt || !available()) {
                        Thread.sleep(100);
                        return 0;
                    }
                    synchronized(this) {
                        p.fd=Os.open(NODE,OsConstants.O_RDWR|OsConstants.O_NONBLOCK|OsConstants.O_CLOEXEC,0);
                        p.events=(short)OsConstants.POLLIN;
                        lastReport=now;
                    }
                }
                if (Os.poll(poll,idle?100:25)>0) {
                    if ((p.revents & (OsConstants.POLLHUP|OsConstants.POLLERR|OsConstants.POLLNVAL))!=0)
                        throw new IOException("Controller removed");
                    if ((p.revents & OsConstants.POLLIN)!=0) {
                        int count=Os.read(p.fd,data,0,data.length);
                        if(count==DualSenseReports.INPUT && data[0]==1) {
                            lastReport=now;
                            return count;
                        }
                    }
                }
                if(now-lastReport<3000)return 0;
            } catch(android.system.ErrnoException e) {
                if(e.errno==OsConstants.EAGAIN || e.errno==OsConstants.EINTR)return 0;
            } catch(IOException ignored) {}
            drop();
            retryAt=now+750;
            return 0;
        }
    }

    private void stream(SSLSocket socket, DataInputStream in, OutputStream out) throws Exception {
        confirmed=0;
        socket.setSoTimeout(3000);
        PadDevice device=new PadDevice();
        DualSenseReports.Input input=new DualSenseReports.Input(android.os.SystemClock.elapsedRealtime());
        Thread reader = new Thread(() -> {
            byte[] frame = new byte[DualSenseReports.OUTPUT];
            byte[] effectsBuffer=new byte[48];
            try {
                while (!closed) {
                    in.readFully(frame);
                    if (closed) break;
                    if (frame[0] == 0) {
                        if(streamPeer!=null && frame[1]=='O') {
                            int event=extras.receive(frame);
                            if(event==1) {
                                HostExtras.remember(settings,streamPeer,socket.getInetAddress(),extras.catalog.mac);
                                notifyUi(true,"Game library updated",null);
                            } else if(event>=4 && event<=8) {
                                notifyUi(true,switch(event) {
                                    case 4 -> "Launch requested";
                                    case 6 -> "Steam is updating. Waiting for the game to be ready…";
                                    case 7 -> "Still updating. Check Steam Downloads and try again.";
                                    case 8 -> "Game running";
                                    default -> "Could not launch this game";
                                },null);
                            }
                            continue;
                        }
                        int state=DualSenseReports.attachment(frame);
                        if (state!=0 && state!=confirmed) {
                            confirmed=state;
                            if(state==requested && !pairing && micButton!=null)
                                notifyUi(true,state==DualSenseReports.DETACHED?
                                        "Gamepad disconnected on PC":"DualSense connected",null);
                        }
                        continue;
                    }
                    byte[] report = DualSenseReports.triggers(frame,effectsBuffer);
                    if (report == null) throw new IOException("Bad feedback frame");
                    if (!paused() && !input.holding && !closed) device.effect(report);
                }
            } catch (Exception e) {
                if (!closed) Log.i(TAG, "Feedback ended: " + e);
            } finally {
                device.effect(DualSenseReports.off());
                if(!closed)closeSocket(socket);
            }
        }, "DualSenseEffects");
        try {
            reader.start();
            notifyUi(true, "DualSense connected", null);
            byte[] data = new byte[DualSenseReports.INPUT];
            DualSenseReports.Mic mic=new DualSenseReports.Mic();
            long retryAt=0;
            int sent=0;
            while (!closed && !socket.isClosed()) {
                int count=device.read(data,input.holding);
                if(micButton!=null && mic.consume(data,count))
                    MAIN.post(()->{ if(!closed && peer==socket)micButton.run(); });
                long now=android.os.SystemClock.elapsedRealtime();
                int desired=requested;
                if (confirmed!=0 && confirmed!=desired && (sent!=desired || now>=retryAt)) {
                    out.write(DualSenseReports.control(desired));
                    sent=desired;
                    retryAt=now+1500;
                }
                byte[] command=extras.take();
                if(command!=null)out.write(command);
                boolean wasHolding=input.holding;
                byte[] next=input.next(now,paused(),data,count);
                if (!wasHolding && input.holding) {
                    device.effect(DualSenseReports.off());
                }
                if (next!=null) out.write(next);
            }
        } finally {
            if(closed && !reconnecting && confirmed!=0) {
                try {
                    out.write(DualSenseReports.control(DualSenseReports.DETACHED));
                    out.flush();
                } catch(IOException ignored) { /* host grace timer handles a dead link */ }
            }
            closeSocket(socket);
            while (reader.isAlive()) {
                try { reader.join(); } catch (InterruptedException ignored) {}
            }
            extras.clear();
            device.drop();
        }
    }
}
