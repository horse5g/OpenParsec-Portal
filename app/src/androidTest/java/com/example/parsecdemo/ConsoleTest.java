package com.example.parsecdemo;

import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;

/** Capture only our own test windows using offline fixtures. No credentials required. */
public class ConsoleTest {
    private final Instrumentation i=InstrumentationRegistry.getInstrumentation();
    private View find(View v,String label) {
        if(label.contentEquals(String.valueOf(v.getContentDescription())) ||
                (v instanceof TextView t && label.contentEquals(t.getText()))) return v;
        if(v instanceof ViewGroup g) for(int j=0;j<g.getChildCount();j++){
            View hit=find(g.getChildAt(j),label);
            if(hit!=null) return hit;
        }
        return null;
    }
    private void shot(android.app.Activity a,String name) throws Exception {
        SystemClock.sleep(650);
        Window w=a.getWindow();
        Bitmap b=Bitmap.createBitmap(w.getDecorView().getWidth(),w.getDecorView().getHeight(),Bitmap.Config.ARGB_8888);
        CountDownLatch l=new CountDownLatch(1);
        PixelCopy.request(w,b,r->{if(r==PixelCopy.SUCCESS)l.countDown();},new Handler(Looper.getMainLooper()));
        assertTrue(l.await(3,TimeUnit.SECONDS));
        try(OutputStream f=a.openFileOutput(name+".png",0)){b.compress(Bitmap.CompressFormat.PNG,100,f);}
        b.recycle();
    }
    private <T extends android.app.Activity> T launch(Class<T> type) {
        return type.cast(i.startActivitySync(new Intent(i.getTargetContext(),type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
    }
    @Test public void launcher() throws Exception {
        HostListActivity a=launch(HostListActivity.class);
        View root=a.getWindow().getDecorView();
        try {
            ParsecApi.Host pc=new ParsecApi.Host("test","Studio PC","Test",true);
            i.runOnMainSync(()->a.showHosts(Collections.singletonList(pc)));
            shot(a,"home");
            i.runOnMainSync(()->find(root,"Computer details").performClick());
            SystemClock.sleep(400);
            assertNotNull(ConsoleUi.Sheet.current(a));
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_BUTTON_A);
            SystemClock.sleep(500);
            assertNull(ConsoleUi.Sheet.current(a));
            assertNotNull(find(root,"Host Resolution"));
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_BUTTON_B);
            SystemClock.sleep(300);
            assertNull(find(root,"Close"));
            i.runOnMainSync(()->find(root,"Stream settings").performClick());
            i.runOnMainSync(()->find(root,"Open settings").performClick());
            assertNotNull(find(root,"Low Latency Video"));
            Settings prefs=new Settings(a);
            boolean original=prefs.experimentalRenderer();
            View experimental=(View)find(root,"Experimental Renderer").getParent();
            i.runOnMainSync(experimental::performClick);
            assertEquals(!original,prefs.experimentalRenderer());
            i.runOnMainSync(experimental::performClick);
            assertEquals(original,prefs.experimentalRenderer());
            shot(a,"graphics");
            i.runOnMainSync(()->((View)find(root,"Host Resolution").getParent()).performClick());
            SystemClock.sleep(350);
            assertNotNull(ConsoleUi.Sheet.current(a));
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_BUTTON_B);
            SystemClock.sleep(350);
            assertNull(ConsoleUi.Sheet.current(a));
            assertNotNull(find(root,"Host Resolution"));
            i.runOnMainSync(()->{
                if(find(root,"Close")!=null) find(root,"Close").performClick();
                a.showHosts(Arrays.asList(pc,new ParsecApi.Host("two","Atlas","",true),new ParsecApi.Host("three","Laptop","",false)));
            });
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT);
            shot(a,"multi");
            assertNotNull(find(root,"Atlas"));
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT);
            SystemClock.sleep(260);
            assertNotNull(find(root,"Laptop"));
            i.runOnMainSync(()->find(root,"Settings").performClick());
            shot(a,"settings");
            assertNotNull(find(root,"Built-in controller"));
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_BUTTON_B);
            SystemClock.sleep(300);
            assertNull(find(root,"Close"));
        } finally {i.runOnMainSync(a::finish);}
    }
    @Test public void recentComputers() throws Exception {
        HostListActivity a=launch(HostListActivity.class);
        Settings settings=new Settings(a);
        List<ParsecApi.Host> pcs=Arrays.asList(
                new ParsecApi.Host("one","Desktop","",true),
                new ParsecApi.Host("two","Studio","",true),
                new ParsecApi.Host("three","Travel","",false));
        View root=a.getWindow().getDecorView();
        try {
            i.runOnMainSync(()->{
                settings.clearSession();
                a.showHosts(pcs);
                find(root,"Studio, online").performClick();
                assertTrue(find(root,"Studio, online").isSelected());
                find(root,"Travel, offline").performClick();
                assertEquals(Arrays.asList("three","two"),new Settings(a).recentPeers());
                a.showHosts(pcs);
                View first=find(root,"Travel, offline");
                ViewGroup row=(ViewGroup)first.getParent();
                assertSame(first,row.getChildAt(0));
                assertSame(find(root,"Studio, online"),row.getChildAt(1));
                find(root,"Studio, online").performClick();
                assertEquals(Arrays.asList("two","three"),settings.recentPeers());
            });
        } finally {i.runOnMainSync(()->{settings.clearSession(); a.finish();});}
    }
    @Test public void controls() throws Exception {
        ControllerCheckActivity a=launch(ControllerCheckActivity.class);
        try {shot(a,"controller");} finally {i.runOnMainSync(a::finish);}
    }
    @Test public void login() throws Exception {
        LoginActivity a=launch(LoginActivity.class);
        try {
            shot(a,"login");
            i.runOnMainSync(()->find(a.getWindow().getDecorView(),"Sign in").performClick());
            SystemClock.sleep(300);
            assertNotNull(ConsoleUi.Sheet.current(a));
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_BUTTON_A);
            SystemClock.sleep(300);
            assertNull(ConsoleUi.Sheet.current(a));
        } finally {i.runOnMainSync(a::finish);}
    }
}
