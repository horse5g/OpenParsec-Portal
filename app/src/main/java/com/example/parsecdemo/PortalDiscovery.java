package com.example.parsecdemo;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.SystemClock;
import java.io.IOException;
import java.net.*;

/** Discovery hints only. The TLS handshake and both approvals still gate input. */
final class PortalDiscovery implements AutoCloseable {
    private final Thread worker;
    private volatile boolean closed;
    private volatile DatagramSocket socket;
    private final WifiManager wifi;
    private final InetAddress local;
    private final boolean pairing;
    private final long until;

    PortalDiscovery(Context context,InetAddress address,boolean pairing,long until) {
        wifi=context.getApplicationContext().getSystemService(WifiManager.class);
        local=address;
        this.pairing=pairing;
        this.until=until;
        worker=new Thread(this::listen,"PortalDiscovery");
        worker.start();
    }

    static boolean answer(byte[] buffer,int length,boolean pairing) {
        if(length!=20 || buffer.length<20 || buffer[0]!='O' || buffer[1]!='P'
                || buffer[2]!=(pairing?'P':'Q') || buffer[3]!='1')return false;
        buffer[2]='R';
        return true;
    }

    static boolean neighbor(InetAddress local,InetAddress peer,int prefix) {
        if(!(peer instanceof Inet4Address) || !peer.isSiteLocalAddress() || peer.equals(local)
                || !(local instanceof Inet4Address) || prefix<8 || prefix>30) return false;
        byte[] a=local.getAddress(),b=peer.getAddress();
        for(int i=0;i<prefix;i++) if(((a[i/8]^b[i/8]) & (128>>(i%8)))!=0) return false;
        return true;
    }

    private void listen() {
        WifiManager.MulticastLock lock=null;
        try(DatagramSocket udp=new DatagramSocket(null)) {
            socket=udp;
            if(closed)return;
            NetworkInterface nic=NetworkInterface.getByInetAddress(local);
            if(nic==null)return;
            int prefix=0;
            for(InterfaceAddress a:nic.getInterfaceAddresses())
                if(local.equals(a.getAddress()))prefix=a.getNetworkPrefixLength();
            if(prefix==0)return;
            udp.bind(new InetSocketAddress(48628));
            if(wifi!=null) {
                try {lock=wifi.createMulticastLock("OpenParsec discovery");lock.acquire();}
                catch(RuntimeException ignored) {lock=null;}
            }
            long next=0;
            byte[] buf=new byte[21];
            DatagramPacket packet=new DatagramPacket(buf,buf.length);
            while(!closed) {
                long left=until-SystemClock.elapsedRealtime();
                if(left<=0)return;
                udp.setSoTimeout((int)Math.min(120000,left));
                packet.setLength(buf.length);
                udp.receive(packet);
                long now=SystemClock.elapsedRealtime();
                if(closed || now<next || !neighbor(local,packet.getAddress(),prefix) ||
                        !answer(buf,packet.getLength(),pairing))continue;
                next=now+250;
                udp.send(packet);
            }
        } catch(IOException | SecurityException ignored) {
            // Direct address and saved pairing still work when broadcast is blocked.
        } finally {
            if(lock!=null && lock.isHeld())lock.release();
        }
    }
    public void close() {
        closed=true;
        DatagramSocket s=socket;
        if(s!=null)s.close();
    }
}
