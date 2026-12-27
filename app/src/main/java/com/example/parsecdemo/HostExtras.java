package com.example.parsecdemo;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;

/** Bounded metadata on the already pinned TLS connection. No executable paths. */
final class HostExtras {
    static final class Catalog {
        final int revision;
        final String[] games;
        final String mac;
        final String[] keys;
        final boolean big;
        Catalog(int id,String[] names,String address,String[] ids,boolean big) {
            revision=id; games=names; mac=address;keys=ids;this.big=big;
        }
        int find(String key) {
            if(HomeLibrary.BIG.equals(key))return big?64:-1;
            return Arrays.asList(keys).indexOf(key);
        }
        Catalog(int id,String[] names,String address) { this(id,names,address,new String[0],false); }
    }
    volatile Catalog catalog;
    private ByteArrayOutputStream data;
    private final AtomicReference<byte[]> pending=new AtomicReference<>();

    void clear() { catalog=null; data=null; pending.set(null); }

    boolean request(Catalog displayed,int index) {
        if(displayed==null || catalog!=displayed || index<0 || (index==64?!displayed.big:index>=displayed.games.length))return false;
        byte[] packet=new byte[64];
        ByteBuffer.wrap(packet).putInt(0x004f5058).putInt(displayed.revision).put((byte)index);
        return pending.compareAndSet(null,packet);
    }
    byte[] take() {return pending.getAndSet(null);}

    // 1 = catalog received, 4/5 = launch acknowledgement.
    int receive(byte[] frame) {
        if(frame.length!=23 || frame[0]!=0 || frame[1]!='O' || frame[2]!='P' || frame[3]!='X')return 0;
        int flag=frame[4], n=frame[5];
        if(flag==4 || flag==5)return flag;
        if((flag&1)!=0)data=new ByteArrayOutputStream();
        if(flag<0 || flag>3 || n<=0 || n>17 || data==null || data.size()+n>32768){data=null;return 0;}
        data.write(frame,6,n);
        if((flag&2)==0)return 0;
        try {
            JSONObject obj=new JSONObject(new String(data.toByteArray(),StandardCharsets.UTF_8));
            JSONArray titles=obj.getJSONArray("titles");
            int id=obj.getInt("id");
            if(titles.length()>64 || id<=0)return 0;
            String[] games=new String[titles.length()];
            for(int i=0;i<games.length;i++){
                String label=titles.getString(i).replaceAll("[\\p{Cc}\\p{Cf}]"," ").trim();
                if(label.length()>64 || label.isEmpty())return 0;
                games[i]=label;
            }
            String mac=obj.optString("mac","");
            pending.set(null);
            JSONArray ids=obj.optJSONArray("keys");
            String[] keys=new String[ids==null?0:ids.length()];
            if(ids!=null && keys.length!=games.length)return 0;
            for(int i=0;i<keys.length;i++) {
                keys[i]=ids.getString(i);
                if(!HomeLibrary.valid(keys[i]))return 0;
            }
            catalog=new Catalog(id,games,valid(mac)?mac:null,keys,obj.optBoolean("big"));
            return 1;
        } catch(Exception ignored){return 0;}
        finally {data=null;}
    }

    static boolean valid(String address) {
        return address!=null && address.matches("[0-9A-F][02468ACE][0-9A-F]{10}") && !address.equals("000000000000");
    }
    static byte[] packet(String address) {
        if(!valid(address))throw new IllegalArgumentException();
        byte[] packet=new byte[102];
        Arrays.fill(packet,0,6,(byte)255);
        for(int i=0;i<96;i++) {
            int pos=(i%6)*2;
            packet[i+6]=(byte)Integer.parseInt(address.substring(pos,pos+2),16);
        }
        return packet;
    }
    static void remember(SharedPreferences prefs,String peer,InetAddress host,String mac) {
        if(peer==null || peer.isEmpty() || !prefs.contains("host"))return;
        if(valid(mac) && host instanceof Inet4Address && host.isSiteLocalAddress())
            prefs.edit().putString("wakePeer",peer).putString("wakeMac",mac)
                    .putString("wakeIp",host.getHostAddress()).apply();
        else forget(prefs);
    }
    static void forget(SharedPreferences prefs) {
        prefs.edit().remove("wakeMac").remove("wakeIp").remove("wakePeer").apply();
    }
    static boolean saved(Context c,String peer) {
        SharedPreferences p=DualSenseLink.prefs(c);
        return peer!=null && !peer.isEmpty() && peer.equals(p.getString("wakePeer",""))
                && valid(p.getString("wakeMac","")) && DualSenseLink.permitted(c,peer);
    }
    static boolean wake(Context c,String peer) {
        if(!saved(c,peer))return false;
        SharedPreferences prefs=DualSenseLink.prefs(c);
        try {
            byte[] magic=packet(prefs.getString("wakeMac",""));
            InetAddress local=DualSenseLink.address();
            InetAddress host=InetAddress.getByName(prefs.getString("wakeIp",""));
            for(InterfaceAddress address:NetworkInterface.getByInetAddress(local).getInterfaceAddresses()){
                if(!address.getAddress().equals(local) || address.getBroadcast()==null ||
                        !PortalDiscovery.neighbor(local,host,address.getNetworkPrefixLength()))continue;
                try(DatagramSocket socket=new DatagramSocket(new InetSocketAddress(local,0))) {
                    socket.setBroadcast(true);
                    DatagramPacket p=new DatagramPacket(magic,magic.length,address.getBroadcast(),9);
                    for(int i=0;i<3;i++)socket.send(p);
                    return true;
                }
            }
        } catch(Exception ignored){}
        return false;
    }
}
