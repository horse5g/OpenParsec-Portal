package com.example.parsecdemo;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.net.ssl.*;
import org.json.*;

/** One bounded launcher sync. Uses the paired identities without starting a pad or profile. */
final class HomeLibrary implements AutoCloseable {
    static final String BIG="big-picture";
    static final String DESKTOP="desktop";
    private static final String PROTOCOL="openparsec-library-1";
    private static final String CACHE="shelf31";
    static final class Entry {
        final String key,title,source,cover,hero;
        Entry(String key,String title,String source,String cover) {this(key,title,source,cover,"");}
        Entry(String key,String title,String source,String cover,String hero) {
            this.hero=hero;
            this.key=key;this.title=title;this.source=source;this.cover=cover;
        }
    }
    final static class Shelf {
        final String peer;
        final boolean big;
        final List<Entry> titles;
        Shelf(String peer,boolean big,List<Entry> titles){this.peer=peer;this.big=big;this.titles=titles;}
        boolean populated(){return big || !titles.isEmpty();}
        List<Entry> sorted(List<String> recent) {
            List<Entry> result=new ArrayList<>(titles);
            result.sort(Comparator.comparingInt((Entry g)->{
                int i=recent.indexOf(g.key);
                return i<0?Integer.MAX_VALUE:i;
            }).thenComparing(g->g.title,String.CASE_INSENSITIVE_ORDER));
            if(big)result.add(0,new Entry(BIG,"Steam Big Picture","Steam",""));
            result.add(0,new Entry(DESKTOP,"Desktop","Windows",""));
            return result;
        }
    }

    static boolean bound(Context c,String peer) {
        SharedPreferences p=DualSenseLink.prefs(c);
        return peer!=null && !peer.isEmpty() && DualSenseLink.permitted(c,peer)
                && peer.equals(p.getString("peer",p.getString("libraryPeer","")));
    }
    static String candidate(Context c,ParsecApi.Host selected,List<ParsecApi.Host> hosts) {
        SharedPreferences p=DualSenseLink.prefs(c);
        if(!selected.online || selected.peerId.isEmpty() || !DualSenseLink.permitted(c,selected.peerId)
                || p.contains("peer") || p.contains("libraryPeer"))return "";
        String name=selected.name.trim();
        if(name.isEmpty() || name.equals("(unnamed)"))return "";
        int matches=0;
        for(ParsecApi.Host h:hosts)if(name.equalsIgnoreCase(h.name.trim()))matches++;
        return matches==1?name:"";
    }

    // Called after mutual TLS. A name can fill a missing library association,
    // never replace a saved choice or authorize the controller itself.
    static boolean linkShared(Context c,String peer,String pin,String candidate,String computer,Shelf list) {
        SharedPreferences p=DualSenseLink.prefs(c);
        if(!pin.equals(p.getString("host","")) || !DualSenseLink.permitted(c,peer))return false;
        if(bound(c,peer))return true;
        if(peer.isEmpty() || p.contains("peer") || p.contains("libraryPeer") || !list.populated()
                || candidate.isEmpty() || !candidate.equalsIgnoreCase(computer))return false;
        p.edit().putString("libraryPeer",peer).apply();
        return true;
    }
    static void reset(SharedPreferences.Editor edit) {
        edit.remove(CACHE).remove("libraryPeer").remove("lastGames");
    }
    static List<String> recent(Context c) {
        String value=DualSenseLink.prefs(c).getString("lastGames","");
        return value.isEmpty()?new ArrayList<>():new ArrayList<>(Arrays.asList(value.split(",")));
    }
    static void launched(Context c,String peer,String key) {
        if(!bound(c,peer)||!valid(key))return;
        List<String> list=recent(c);
        list.remove(key);
        list.add(0,key);
        if(list.size()>64)list.remove(list.size()-1);
        DualSenseLink.prefs(c).edit().putString("lastGames",android.text.TextUtils.join(",",list)).apply();
    }
    static Shelf cached(Context c,String peer) {
        if(bound(c,peer))try {
            String raw=DualSenseLink.prefs(c).getString(CACHE,"");
            if(!raw.isEmpty())return parse(peer,raw);
        } catch(Exception ignored){}
        return new Shelf(peer,false,Collections.emptyList());
    }
    static boolean valid(String s){return s!=null && s.matches("[0-9A-F]{32}");}
    static Shelf parse(String peer,String raw)throws JSONException {
        JSONObject root=new JSONObject(raw);
        JSONArray entries=root.getJSONArray("entries");
        if(entries.length()>64)throw new JSONException("Too many games");
        List<Entry> games=new ArrayList<>();
        Set<String> keys=new HashSet<>();
        for(int i=0;i<entries.length();i++) {
            JSONObject item=entries.getJSONObject(i);
            String key=item.getString("key"), art=item.optString("cover",""), hero=item.optString("hero","");
            String title=item.getString("title").replaceAll("[\\p{Cc}\\p{Cf}]"," ").trim();
            String source=item.getString("source");
            if(!valid(key) || !keys.add(key) || (!art.isEmpty()&&!valid(art)) ||
                (!hero.isEmpty()&&!valid(hero)) || title.length()>64 ||
                title.isEmpty() || !source.matches("[A-Za-z0-9 ]{1,16}"))throw new JSONException("Invalid title");
            games.add(new Entry(key,title,source,art,hero));
        }
        return new Shelf(peer,root.optBoolean("big"),games);
    }

    interface Callback { void done(Shelf shelf); }
    private volatile SSLServerSocket server;
    private volatile SSLSocket socket;
    private volatile PortalDiscovery discovery;
    private volatile boolean stopped;
    private final Context context;
    private final String peer,candidate,pin;
    private final Callback callback;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Callback coversReady;
    private final java.util.function.Consumer<String> artReady;
    HomeLibrary(Context c,String peer,Callback callback) {
        this(c,peer,"",callback,null,null);
    }
    HomeLibrary(Context c,String peer,String candidate,Callback callback,Callback coversReady,java.util.function.Consumer<String> artReady) {
        this.coversReady=coversReady;
        this.artReady=artReady;
        context=c.getApplicationContext();
        this.peer=peer;
        this.candidate=candidate;
        pin=DualSenseLink.prefs(c).getString("host","");
        this.callback=callback;
        new Thread(this::run,"LibrarySync").start();
    }
    static File file(Context c,String tag){return new File(new File(c.getCacheDir(),"game-art"),tag+".jpg");}
    private static byte[] block(DataInputStream in,int max)throws IOException {
        int count=in.readInt();
        if(count<0 || count>max)throw new IOException("Too large");
        byte[] bytes=new byte[count];in.readFully(bytes);return bytes;
    }
    private Shelf download(SSLSocket connection)throws Exception {
        DataInputStream in=new DataInputStream(new BufferedInputStream(connection.getInputStream()));
        String raw=new String(block(in,49152),StandardCharsets.UTF_8);
        Shelf list=parse(peer,raw);
        if(stopped || !linkShared(context,peer,pin,candidate,new JSONObject(raw).optString("computer",""),list))
            return null;
        byte[] flags=new byte[list.titles.size()];
        Set<String> kept=new HashSet<>();
        File folder=new File(context.getCacheDir(),"game-art");
        folder.mkdirs();
        for(int i=0;i<flags.length;i++) {
            Entry game=list.titles.get(i);
            if(missing(game.cover,kept))flags[i]|=1;
            if(missing(game.hero,kept))flags[i]|=2;
        }
        OutputStream out=connection.getOutputStream();
        if(flags.length!=0){out.write(flags);out.flush();}
        for(int i=0;i<flags.length && !stopped;i++)if((flags[i]&1)!=0)
            receive(in,list.titles.get(i).cover,147456);
        if(stopped || !bound(context,peer))throw new IOException("Cancelled");
        File[] files=folder.listFiles();
        if(files!=null)for(File f:files)if(!kept.contains(f.getName()))f.delete();
        DualSenseLink.prefs(context).edit().putString(CACHE,raw).apply();
        // The library is usable now. Launching can cancel the optional art pass.
        if(coversReady!=null)main.post(()->{if(!stopped)coversReady.done(list);});
        try {
            for(int i=0;i<flags.length && !stopped;i++)if((flags[i]&2)!=0) {
                Entry e=list.titles.get(i);
                if(receive(in,e.hero,491520) && artReady!=null)
                    main.post(()->{if(!stopped)artReady.accept(e.hero);});
            }
        } catch(IOException ignored) { /* Missing backdrops retry on the next refresh. */ }
        return list;
    }
    private boolean missing(String tag,Set<String> kept) {
        if(tag.isEmpty())return false;
        File image=file(context,tag);
        kept.add(image.getName());
        return image.length()==0;
    }
    private boolean receive(DataInputStream in,String tag,int limit)throws IOException {
        byte[] bytes=block(in,limit);
        if(bytes.length==0 || stopped)return false;
        File image=file(context,tag);
        File tmp=File.createTempFile(tag,".tmp",image.getParentFile());
        try {
            try(FileOutputStream f=new FileOutputStream(tmp)){f.write(bytes);}
            return !stopped && tmp.renameTo(image);
        } finally {tmp.delete();}
    }
    private Shelf fetch()throws Exception {
        if(Build.VERSION.SDK_INT<29 || pin.isEmpty() || (!bound(context,peer) && candidate.isEmpty()))return null;
        InetAddress local=DualSenseLink.address();
        SSLContext tls=DualSenseTls.context(pin,false);
        try(SSLServerSocket s=(SSLServerSocket)tls.getServerSocketFactory().createServerSocket()) {
            server=s;
            if(stopped)return null;
            s.setReuseAddress(true);s.setNeedClientAuth(true);
            s.bind(new InetSocketAddress(local,DualSenseLink.PORT),1);
            long end=SystemClock.elapsedRealtime()+15000;
            discovery=new PortalDiscovery(context,local,false,end);
            while(!stopped) {
                long left=end-SystemClock.elapsedRealtime();
                if(left<=0)return null;
                s.setSoTimeout((int)left);
                try(SSLSocket conn=(SSLSocket)s.accept()) {
                    socket=conn;
                    if(stopped)return null;
                    SSLParameters params=conn.getSSLParameters();
                    params.setApplicationProtocols(new String[]{PROTOCOL});
                    conn.setSSLParameters(params);
                    conn.setSoTimeout(5000);conn.setTcpNoDelay(true);
                    conn.startHandshake();
                    if(!PROTOCOL.equals(conn.getApplicationProtocol()))return null;
                    discovery.close();
                    return download(conn);
                } catch(SSLHandshakeException rejected) { /* Only the pinned PC can sync. */ }
                finally {socket=null;}
            }
        }
        return null;
    }
    private void run() {
        Shelf result=null;
        try {result=fetch();}catch(Exception ignored){}
        finally {if(discovery!=null)discovery.close();}
        Shelf value=result;
        main.post(()->{if(!stopped)callback.done(value);});
    }
    @Override public void close() {
        stopped=true;
        if(discovery!=null)discovery.close();
        try {if(server!=null)server.close();}catch(IOException ignored){}
        SSLSocket conn=socket;
        if(conn!=null)new Thread(()->{try{conn.close();}catch(IOException ignored){}},"CloseSync").start();
    }
}
