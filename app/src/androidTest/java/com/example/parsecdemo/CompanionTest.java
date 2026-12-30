package com.example.parsecdemo;

import android.content.Context;
import android.os.SystemClock;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.Assume;
import static org.junit.Assert.*;

public class CompanionTest {
    @Test public void peerScope() {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Assume.assumeTrue(c.getPackageName().endsWith(".maptest"));
        var prefs=DualSenseLink.prefs(c);
        assertFalse(prefs.contains("host"));
        try {
            prefs.edit().putString("host","test").putString("peer","one").putBoolean("enabled",true).commit();
            assertTrue(DualSenseLink.permitted(c,"one"));
            assertFalse(DualSenseLink.permitted(c,"two"));
            assertFalse(DualSenseLink.canOffer(c));
            prefs.edit().remove("peer").commit();
            assertTrue(DualSenseLink.permitted(c,"two"));
            prefs.edit().putBoolean("enabled",false).commit();
            assertFalse(DualSenseLink.permitted(c,"one"));
        } finally { prefs.edit().clear().commit(); }
    }

    @Test public void automaticLibraryScope(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Assume.assumeTrue(c.getPackageName().endsWith(".maptest"));
        var p=DualSenseLink.prefs(c);
        assertFalse(p.contains("host"));
        try {
            p.edit().putString("host","pinned").putBoolean("enabled",true).commit();
            var pc=new ParsecApi.Host("one","Studio","",true);
            var duplicate=new ParsecApi.Host("two","STUDIO","",false);
            var list=new HomeLibrary.Shelf("one",true,java.util.Collections.emptyList());
            assertEquals("",HomeLibrary.candidate(c,pc,java.util.Arrays.asList(pc,duplicate)));
            String name=HomeLibrary.candidate(c,pc,java.util.Collections.singletonList(pc));
            assertEquals("Studio",name);
            assertFalse(HomeLibrary.linkShared(c,"one","other",name,"studio",list));
            assertFalse(HomeLibrary.linkShared(c,"one","pinned",name,"Office",list));
            assertFalse(HomeLibrary.linkShared(c,"one","pinned",name,"studio",
                    new HomeLibrary.Shelf("one",false,java.util.Collections.emptyList())));
            assertTrue(HomeLibrary.linkShared(c,"one","pinned",name,"STUDIO",list));
            assertTrue(HomeLibrary.bound(c,"one"));
            assertFalse(HomeLibrary.linkShared(c,"two","pinned",name,"studio",list));
            assertFalse(HomeLibrary.bound(c,"two"));
        } finally { p.edit().clear().commit(); }
    }

    // Opt-in integration fixture. Compare the separate test helper's displayed
    // code via run-as in an isolated debug package. Never touch a real pairing.
    @Test public void pairAndResume() throws Exception {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Assume.assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("testBus"))
                && c.getPackageName().endsWith(".maptest"));
        var prefs=DualSenseLink.prefs(c);
        assertFalse(prefs.contains("host"));
        File proof=new File(c.getFilesDir(),"bus-proof");
        Files.deleteIfExists(proof.toPath());
        CountDownLatch request=new CountDownLatch(1), paired=new CountDownLatch(1), live=new CountDownLatch(1);
        AtomicReference<String> match=new AtomicReference<>();
        DualSenseLink link=new DualSenseLink(c,true,(up,text,code)->{
            if(code!=null){match.set(code.replace(" ",""));request.countDown();}
            if(text.equals("Paired"))paired.countDown();
        },null,"fixture");
        try {
            assertTrue("pair request",request.await(45,TimeUnit.SECONDS));
            for(int i=0;i<160 && !proof.exists();i++)SystemClock.sleep(125);
            assertTrue("compare codes",proof.exists() && match.get().equals(new String(Files.readAllBytes(proof.toPath())).trim()));
            link.confirm();
            assertTrue("pair result",paired.await(5,TimeUnit.SECONDS));
            link.close();
            assertTrue(DualSenseLink.permitted(c,"fixture"));
            assertFalse(DualSenseLink.permitted(c,"unrelated"));
            String picked=null;
            if("true".equals(InstrumentationRegistry.getArguments().getString("testCover"))) {
                for(int pass=0;pass<2;pass++) {
                    CountDownLatch synced=new CountDownLatch(1);
                    AtomicReference<HomeLibrary.Shelf> library=new AtomicReference<>();
                    try(HomeLibrary sync=new HomeLibrary(c,"fixture",result->{library.set(result);synced.countDown();})) {
                        assertTrue("read-only sync",synced.await(17,TimeUnit.SECONDS));
                        assertNotNull("paired library missing",library.get());
                        assertTrue(library.get().big);
                        assertEquals(1,library.get().titles.size());
                        HomeLibrary.Entry game=library.get().titles.get(0);
                        assertEquals("Controller fixture",game.title);
                        assertTrue(HomeLibrary.valid(game.cover));
                        assertTrue(HomeLibrary.valid(game.hero));
                        assertNotEquals(game.cover,game.hero);
                        File hero=HomeLibrary.file(c,game.hero);
                        assertTrue(hero.length()>100 && hero.length()<=491520);
                        android.graphics.Bitmap art=android.graphics.BitmapFactory.decodeFile(hero.getPath());
                        assertTrue(art.getWidth()>420 && art.getWidth()<=1920 && art.getHeight()<=1080);
                        art.recycle();
                        File file=HomeLibrary.file(c,game.cover);
                        assertTrue("cover file",file.length()>100);
                        assertNotNull(android.graphics.BitmapFactory.decodeFile(file.getPath()));
                        assertTrue(HomeLibrary.cached(c,"unrelated").titles.isEmpty());
                        picked=game.key;
                    }
                }
            }
            CountDownLatch launched=new CountDownLatch(1);
            link=new DualSenseLink(c,false,(up,text,code)->{
                if(up)live.countDown();
                if("Launch requested".equals(text))launched.countDown();
            },null,"fixture");
            link.suspendInput(true);
            assertTrue("pinned stream",live.await(12,TimeUnit.SECONDS));
            if("true".equals(InstrumentationRegistry.getArguments().getString("testTools"))) {
                for(int i=0;i<50 && link.extras.catalog==null;i++)SystemClock.sleep(100);
                HostExtras.Catalog list=link.extras.catalog;
                assertNotNull(list);
                assertArrayEquals(new String[]{"Controller fixture"},list.games);
                assertEquals("020000000001",list.mac);
                assertFalse(link.extras.request(list,1));
                if(picked!=null) {
                    assertEquals(0,list.find(picked));
                    assertEquals(64,list.find(HomeLibrary.BIG));
                }
                assertTrue(link.extras.request(list,picked==null?0:list.find(picked)));
                assertTrue("launch response",launched.await(5,TimeUnit.SECONDS));
                assertTrue(HostExtras.saved(c,"fixture"));
                assertFalse(HostExtras.saved(c,"unrelated"));
            } else SystemClock.sleep(900);
        } finally {
            link.close();
            Files.deleteIfExists(proof.toPath());
            prefs.edit().clear().commit();
        }
    }
}
