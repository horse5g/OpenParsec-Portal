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
    void shot(android.app.Activity a,String name) throws Exception {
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
        T activity=type.cast(i.startActivitySync(new Intent(i.getTargetContext(),type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        // A cold emulator can resume an activity before its window accepts input.
        long until=SystemClock.uptimeMillis()+4500;
        while(!activity.hasWindowFocus() && SystemClock.uptimeMillis()<until)SystemClock.sleep(25);
        assertTrue("window ready for input",activity.hasWindowFocus());
        return activity;
    }
    private void checkSheetFocus(android.app.Activity a,String label) throws Exception {
        ConsoleUi.Sheet sheet=ConsoleUi.Sheet.current(a);
        assertNotNull(sheet);
        CountDownLatch ready=new CountDownLatch(1);
        i.runOnMainSync(()->sheet.postOnAnimation(ready::countDown));
        assertTrue("sheet first frame",ready.await(3,TimeUnit.SECONDS));
        i.runOnMainSync(()->{
            View target=find(sheet,label);
            assertNotNull(target);
            assertSame(target,sheet.findFocus());
        });
    }
    @Test public void gamesHome() throws Exception {
        android.content.Context c=i.getTargetContext();
        org.junit.Assume.assumeTrue(c.getPackageName().endsWith(".maptest"));
        var prefs=DualSenseLink.prefs(c);
        assertFalse(prefs.contains("host"));
        String first="1234567890ABCDEF1234567890ABCDEF", next="1234567890ABCDEF1234567890ABCDE1";
        org.json.JSONArray entries=new org.json.JSONArray();
        String[] titles={"Drift Circuit","OpenParsec","Skyward","The Lost Signal","Mountain Road","Starlight","Wavelength","Waypoint"};
        File image=HomeLibrary.file(c,next);
        image.getParentFile().mkdirs();
        try(InputStream art=c.getResources().openRawResource(R.drawable.parsec_logo)){
            java.nio.file.Files.copy(art,image.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        String wide="FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF";
        File backdrop=HomeLibrary.file(c,wide);
        // An optional local landscape fixture lives only in the isolated test APK.
        try(InputStream in=i.getContext().getAssets().open("landscape.jpg")) {
            android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();
            bounds.inSampleSize=4;
            Bitmap art=android.graphics.BitmapFactory.decodeStream(in,null,bounds);
            try(OutputStream out=new FileOutputStream(backdrop)){art.compress(Bitmap.CompressFormat.JPEG,90,out);}
            art.recycle();
        } catch(FileNotFoundException absent) {wide="";}
        for(int n=0;n<titles.length;n++)entries.put(new org.json.JSONObject().put("key",n==0?first:first.substring(0,31)+n)
            .put("title",titles[n]).put("source",n==1?"PC":"Steam").put("cover",n==1?next:"").put("hero",n==1?wide:""));
        prefs.edit().putString("host","fixture").putString("peer","pc").putBoolean("enabled",true)
            .putString("shelf31",new org.json.JSONObject().put("big",true).put("entries",entries).toString()).commit();
        HomeLibrary.launched(c,"pc",next);
        HostListActivity a=launch(HostListActivity.class);
        View root=a.getWindow().getDecorView();
        java.util.concurrent.atomic.AtomicReference<Intent> intent=new java.util.concurrent.atomic.AtomicReference<>();
        Instrumentation.ActivityMonitor intercept=new Instrumentation.ActivityMonitor(){
            @Override public Instrumentation.ActivityResult onStartActivity(Intent launch){
                if(launch.getComponent()==null || !launch.getComponent().getClassName().equals(ParsecActivity.class.getName()))return null;
                intent.set(launch);
                return new Instrumentation.ActivityResult(0,null);
            }
        };
        i.addMonitor(intercept);
        try {
            i.runOnMainSync(()->a.showHosts(Arrays.asList(new ParsecApi.Host("pc","Studio PC","",true),
                    new ParsecApi.Host("other","Travel","",true))));
            assertNotNull(find(root,"Browse games"));
            shot(a,"computers32");
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_BUTTON_R1);
            shot(a,"shelf32");
            assertEquals(next,HomeLibrary.recent(a).get(0));
            assertEquals("OpenParsec",a.getCurrentFocus().getContentDescription());
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_BUTTON_A);
            i.waitForIdleSync();
            assertEquals("pc",intent.get().getStringExtra(HostListActivity.EXTRA_PEER_ID));
            assertEquals(next,intent.get().getStringExtra(HostListActivity.EXTRA_GAME));
            // Consume the same one-shot launch art as the real session without opening a client.
            ConnectionScene[] scenes=new ConnectionScene[1];
            i.runOnMainSync(()->{
                ConnectionScene scene=new ConnectionScene(a,"pc","Studio PC",next);
                scenes[0]=scene;
                ((ViewGroup)a.findViewById(android.R.id.content)).addView(scene,-1,-1);
                assertNotNull(find(scene,"OpenParsec"));
                assertNotNull(find(scene,"Studio PC"));
            });
            shot(a,"connect37");
            i.runOnMainSync(()->((ViewGroup)scenes[0].getParent()).removeView(scenes[0]));
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT);
            shot(a,"steam32");
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_BUTTON_A);
            assertEquals(HomeLibrary.BIG,intent.get().getStringExtra(HostListActivity.EXTRA_GAME));
            for(int n=0;n<8;n++)i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT);
            SystemClock.sleep(420);
            assertEquals("Waypoint",a.getCurrentFocus().getContentDescription());
            int[] pos=new int[2];
            i.runOnMainSync(()->a.getCurrentFocus().getLocationOnScreen(pos));
            assertEquals("last tile inset",.09f*root.getWidth(),pos[0],4);
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
            assertEquals("Play Game",((TextView)a.getCurrentFocus()).getText().toString());
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP);
            assertEquals("Waypoint",a.getCurrentFocus().getContentDescription());
            i.runOnMainSync(()->find(root,"Desktop").performClick());
            assertFalse(intent.get().hasExtra(HostListActivity.EXTRA_GAME));
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_BUTTON_B);
            i.runOnMainSync(()->find(root,"Travel, online").performClick());
            assertNotNull(find(root,"Connect"));
            i.runOnMainSync(()->find(root,"Games").performClick());
            assertNull(find(root,"Drift Circuit"));
        } finally {
            i.removeMonitor(intercept);
            i.runOnMainSync(a::finish);
            prefs.edit().clear().commit();
            new Settings(c).clearSession();
            image.delete();backdrop.delete();
        }
    }

    private void press(int key) {
        i.sendKeyDownUpSync(key);
        i.waitForIdleSync();
    }
    @Test public void idleWake() {
        HostListActivity a=launch(HostListActivity.class);
        Settings settings=new Settings(a);
        boolean previous=settings.idleFade();
        try {
            settings.idleFade(true);
            i.runOnMainSync(()->{
                a.showHosts(Collections.singletonList(new ParsecApi.Host("test","Studio PC","",true)));
                a.onUserInteraction();
            });
            View footer=(View)find(a.getWindow().getDecorView(),"OpenParsec").getParent();
            SystemClock.sleep(9100);
            i.runOnMainSync(()->assertTrue("dimmed after inactivity",footer.getAlpha()<.4f));
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            SystemClock.sleep(350);
            i.runOnMainSync(()->assertEquals(1,footer.getAlpha(),.01f));
        } finally {
            settings.idleFade(previous);
            i.runOnMainSync(a::finish);
        }
    }

    @Test public void firstFrameTransition() {
        HostListActivity a=launch(HostListActivity.class);
        java.util.concurrent.atomic.AtomicLong count=new java.util.concurrent.atomic.AtomicLong(9);
        ConnectionScene[] fixture=new ConnectionScene[1];
        try {
            i.runOnMainSync(()->{
                ConnectionScene scene=new ConnectionScene(a,"fixture","Studio PC",null);
                fixture[0]=scene;
                ((ViewGroup)a.findViewById(android.R.id.content)).addView(scene,-1,-1);
                scene.revealWhenReady(count::get,9);
            });
            ConnectionScene scene=fixture[0];
            SystemClock.sleep(300);
            i.runOnMainSync(()->{assertTrue(scene.isShown());count.incrementAndGet();});
            SystemClock.sleep(500);
            i.runOnMainSync(()->{
                assertFalse(scene.isShown());
                assertEquals(0,scene.getChildCount());
                scene.showStatus("Reconnecting…");
                scene.revealWhenReady(count::get,10);
                scene.showStatus("Waiting for network…");
                count.incrementAndGet();
            });
            SystemClock.sleep(420);
            i.runOnMainSync(()->{
                assertTrue(scene.isShown());
                assertNotNull(find(scene,"Waiting for network…"));
                scene.revealWhenReady(count::get,11);
            });
            SystemClock.sleep(2000);
            i.runOnMainSync(()->assertFalse(scene.isShown()));
        } finally {i.runOnMainSync(a::finish);}
    }

    @Test public void appearanceFeedback() throws Exception {
        HostListActivity a=launch(HostListActivity.class);
        View root=a.getWindow().getDecorView();
        Settings s=new Settings(a);
        int volume=s.menuVolume();
        boolean enabled=s.menuSounds(),particles=s.artParticles(),fade=s.idleFade();
        try {
            i.runOnMainSync(()->{
                a.showHosts(Collections.singletonList(new ParsecApi.Host("test","Studio PC","",true)));
                find(root,"Settings").performClick();
                find(root,"Appearance").performClick();
            });
            i.waitForIdleSync();
            i.runOnMainSync(()->{
                for(String name:new String[]{"Navigation sounds","Particles over artwork","Fade idle controls"})
                    ((View)find(root,name).getParent()).performClick();
                assertEquals(!enabled,s.menuSounds());
                assertEquals(!particles,s.artParticles());
                assertEquals(!fade,s.idleFade());
                ViewGroup row=(ViewGroup)find(root,"Menu volume").getParent();
                assertTrue(row.getChildAt(1).requestFocusFromTouch());
            });
            i.waitForIdleSync();
            assertTrue(a.getCurrentFocus() instanceof com.google.android.material.slider.Slider);
            press(volume>=100?KeyEvent.KEYCODE_DPAD_LEFT:KeyEvent.KEYCODE_DPAD_RIGHT);
            assertEquals(volume>=100?99:volume+1,s.menuVolume());
            shot(a,"volume37");
            assertTrue(a.getCurrentFocus() instanceof com.google.android.material.slider.Slider);
            android.graphics.Rect bounds=new android.graphics.Rect();
            i.runOnMainSync(()->assertTrue(a.getCurrentFocus().getGlobalVisibleRect(bounds)));
            assertEquals(a.getCurrentFocus().getHeight(),bounds.height(),2);
        } finally {
            s.menuSounds(enabled);s.artParticles(particles);s.idleFade(fade);s.menuVolume(volume);
            i.runOnMainSync(a::finish);
        }
    }

    @Test public void settingsNavigation() throws Exception {
        HostListActivity a=launch(HostListActivity.class);
        View root=a.getWindow().getDecorView();
        Settings prefs=new Settings(a);
        int resolution=prefs.resolutionIndex();
        float scale=prefs.cursorScale();
        MenuTheme original=prefs.palette();
        try {
            i.runOnMainSync(()->{
                a.showHosts(Collections.singletonList(new ParsecApi.Host("settings","Studio PC","",true)));
                find(root,"Settings").performClick();
            });
            shot(a,"controller36");
            assertEquals("Controller",((TextView)a.getCurrentFocus()).getText().toString());
            press(KeyEvent.KEYCODE_BUTTON_R1);
            press(KeyEvent.KEYCODE_BUTTON_R1);
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertSame(find(root,"Host Resolution").getParent(),a.getCurrentFocus());
            shot(a,"display36");
            press(KeyEvent.KEYCODE_BUTTON_A);
            shot(a,"picker36");
            assertNotNull(ConsoleUi.Sheet.current(a));
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            press(KeyEvent.KEYCODE_BUTTON_B);
            assertNull(ConsoleUi.Sheet.current(a));
            assertEquals(resolution,prefs.resolutionIndex());
            assertSame(find(root,"Host Resolution").getParent(),a.getCurrentFocus());
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertEquals("Graphics",((TextView)a.getCurrentFocus()).getText().toString());
            press(KeyEvent.KEYCODE_BUTTON_A);
            assertSame(find(root,"Host Refresh Rate").getParent(),a.getCurrentFocus());
            for(int n=0;n<6;n++)press(KeyEvent.KEYCODE_DPAD_DOWN);
            shot(a,"stats36");
            assertSame(find(root,"Detailed Performance Stats").getParent(),a.getCurrentFocus());
            press(KeyEvent.KEYCODE_BUTTON_L1);
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue(a.getCurrentFocus() instanceof com.google.android.material.slider.Slider);
            press(scale==4?KeyEvent.KEYCODE_DPAD_LEFT:KeyEvent.KEYCODE_DPAD_RIGHT);
            assertEquals(scale+(scale==4?-.1f:.1f),prefs.cursorScale(),.001f);
            shot(a,"mouse36");
            press(KeyEvent.KEYCODE_BUTTON_R1);
            press(KeyEvent.KEYCODE_BUTTON_R1);
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertEquals(original.label,a.getCurrentFocus().getContentDescription());
            press(original==MenuTheme.GRAPHITE?KeyEvent.KEYCODE_DPAD_LEFT:KeyEvent.KEYCODE_DPAD_RIGHT);
            assertEquals(original,prefs.palette());
            shot(a,"theme36");
            press(KeyEvent.KEYCODE_BUTTON_A);
            assertNotEquals(original,prefs.palette());
            press(KeyEvent.KEYCODE_BUTTON_R1);
            shot(a,"stream36");
            press(KeyEvent.KEYCODE_BUTTON_B);
            assertNull(find(root,"Close"));
        } finally {
            prefs.resolutionIndex(resolution);prefs.cursorScale(scale);prefs.palette(original);
            i.runOnMainSync(a::finish);
        }
    }

    @Test public void appearance() throws Exception {
        android.content.Context c=i.getTargetContext();
        org.junit.Assume.assumeTrue(c.getPackageName().endsWith(".maptest"));
        Settings settings=new Settings(c);
        MenuTheme original=settings.palette();
        boolean motion=settings.menuMotion(),art=settings.gameArtwork();
        HostListActivity a=launch(HostListActivity.class);
        View root=a.getWindow().getDecorView();
        try {
            i.runOnMainSync(()->{
                a.showHosts(Collections.singletonList(new ParsecApi.Host("test","Studio PC","",true)));
                find(root,"Settings").performClick();
            });
            i.waitForIdleSync();
            i.runOnMainSync(()->find(root,"Appearance").performClick());
            for(MenuTheme color:MenuTheme.values()) {
                i.runOnMainSync(()->find(root,color.label).performClick());
                assertEquals(color,new Settings(a).palette());
            }
            i.runOnMainSync(()->{
                find(root,"Iris").performClick();
                ((View)find(root,"Background motion").getParent()).performClick();
                ((View)find(root,"Game artwork as background").getParent()).performClick();
            });
            assertEquals(!motion,settings.menuMotion());
            assertEquals(!art,settings.gameArtwork());
            shot(a,"colors33");
            i.runOnMainSync(()->find(root,"Close").performClick());
            shot(a,"iris33");
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_BUTTON_R1);
            shot(a,"abstract33");
        } finally {
            settings.palette(original);settings.menuMotion(motion);settings.gameArtwork(art);
            i.runOnMainSync(a::finish);
        }
    }

    @Test public void launcher() throws Exception {
        HostListActivity a=launch(HostListActivity.class);
        View root=a.getWindow().getDecorView();
        try {
            ParsecApi.Host pc=new ParsecApi.Host("test","Studio PC","Test",true);
            i.runOnMainSync(()->a.showHosts(Collections.singletonList(pc)));
            shot(a,"home");
            i.runOnMainSync(()->find(root,"Computer details").performClick());
            i.waitForIdleSync();
            checkSheetFocus(a,"Stream settings");
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_BUTTON_A);
            i.waitForIdleSync();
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
                a.showHosts(Arrays.asList(pc,new ParsecApi.Host("atlas","Atlas","",true),new ParsecApi.Host("laptop","Laptop","",false)));
            });
            i.waitForIdleSync();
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
    @Test public void homeNavigation() throws Exception {
        HostListActivity a=launch(HostListActivity.class);
        View root=a.getWindow().getDecorView();
        try {
            List<ParsecApi.Host> hosts=new ArrayList<>();
            for(int n=0;n<14;n++)hosts.add(new ParsecApi.Host("node"+n,"Node "+n,"",true));
            i.runOnMainSync(()->a.showHosts(hosts));
            i.waitForIdleSync();
            i.runOnMainSync(()->{
                for(int n=1;n<14;n++)find(root,"Node "+n+", online").requestFocusFromTouch();
            });
            SystemClock.sleep(480);
            assertAnchor(a,"Node 13, online");
            i.runOnMainSync(()->{
                for(int n=0;n<3;n++){
                    find(root,"Games").performClick();
                    find(root,"Computers").performClick();
                }
            });
            SystemClock.sleep(580);
            assertAnchor(a,"Node 13, online");
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
            assertSame(find(root,"Connect"),a.getCurrentFocus());
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP);
            assertAnchor(a,"Node 13, online");
        } finally {i.runOnMainSync(a::finish);}
    }
    private void assertAnchor(HostListActivity a,String name) {
        i.runOnMainSync(()->{
            View selected=a.getCurrentFocus();
            assertNotNull(selected);
            assertTrue(selected.isShown());
            assertEquals(name,selected.getContentDescription());
            assertEquals(1,selected.getScaleX(),.01f);
            int[] xy=new int[2];selected.getLocationOnScreen(xy);
            float width=a.getWindow().getDecorView().getWidth();
            assertEquals(width*.09f,xy[0]+selected.getWidth()*.05f,3);
        });
    }
    @Test public void promoteWithMotion() throws Exception {
        HostListActivity a=launch(HostListActivity.class);
        Settings prefs=new Settings(a);
        View root=a.getWindow().getDecorView();
        try {
            i.runOnMainSync(()->{
                prefs.clearSession();
                a.showHosts(Arrays.asList(new ParsecApi.Host("one","Desktop","",true),
                        new ParsecApi.Host("two","Studio","",true),new ParsecApi.Host("three","Travel","",false)));
            });
            i.waitForIdleSync();
            SystemClock.sleep(650);
            java.util.concurrent.atomic.AtomicBoolean moving=new java.util.concurrent.atomic.AtomicBoolean();
            int[] color={-1};
            i.runOnMainSync(()->{
                ConsoleUi.Tile tile=(ConsoleUi.Tile)find(root,"Studio, online");
                color[0]=tile.variant;
                tile.performClick();
                View promoted=find(root,"Studio, online");
                androidx.core.view.OneShotPreDrawListener.add(promoted,()->
                        moving.set(promoted.getTranslationX()>0));
            });
            shot(a,"promoted34");
            if(android.animation.ValueAnimator.areAnimatorsEnabled())assertTrue("no tile movement",moving.get());
            i.runOnMainSync(()->{
                ConsoleUi.Tile promoted=(ConsoleUi.Tile)find(root,"Studio, online");
                assertTrue(promoted.isSelected());
                assertEquals(color[0],promoted.variant);
                assertEquals(0,promoted.getTranslationX(),1);
                assertSame(promoted,((ViewGroup)promoted.getParent()).getChildAt(0));
            });
        } finally {i.runOnMainSync(()->{prefs.clearSession();a.finish();});}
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
            checkSheetFocus(a,"OK");
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_BUTTON_A);
            SystemClock.sleep(300);
            assertNull(ConsoleUi.Sheet.current(a));
        } finally {i.runOnMainSync(a::finish);}
    }
}
