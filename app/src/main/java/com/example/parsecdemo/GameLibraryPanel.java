package com.example.parsecdemo;

import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static com.example.parsecdemo.ConsoleUi.*;

/** The home screen's Games tab. Load small rail covers and one featured image. */
final class GameLibraryPanel extends FrameLayout {
    interface Actions {
        void start(String key);
        void computers();
        void bind();
    }
    private final HostListActivity activity;
    private final float unit;
    private final Actions actions;
    private final HomeRail shelf;
    private final LinearLayout rail,hero;
    private final TextView source,title,hint,play,pc,bindPc;
    final GameBackdrop wall;
    private volatile int artRequest;
    private final Runnable reveal=()->revealSelection();
    private void revealSelection(){
        if(active && !covered && !entries.isEmpty())feature(entries.get(selected));
    }
    private void cancelReveal(){
        removeCallbacks(reveal);
        artRequest++;
    }
    void idle(boolean dim){
        boolean fade=dim && online && note.isEmpty() && !needsBinding();
        quiet(source,fade);quiet(hint,fade);
    }
    void offerArt(String host,String key){
        ConnectionScene.clearOffer();
        if(key==null || !active || !host.equals(peer) || entries.isEmpty())return;
        HomeLibrary.Entry entry=entries.get(selected);
        if(entry.key.equals(key))ConnectionScene.offer(host,entry,wall.current(entry.hero,entry.cover));
    }
    private boolean active,covered;
    private final Settings settings;
    private int accent;
    private List<HomeLibrary.Entry> entries=Collections.emptyList();
    private int selected;
    private boolean online;
    private List<String> recent=Collections.emptyList();
    private String peer="",note="";
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final LruCache<String,Bitmap> covers=new LruCache<>(5*1024*1024) {
        @Override protected int sizeOf(String tag,Bitmap b){return b.getAllocationByteCount();}
    };
    private volatile int version;
    private int d(float n){return Math.round(n*unit);}
    private TextView label(String s,int size,int color) {
        TextView t=text(activity,s,size,color);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,d(size));
        return t;
    }
    GameLibraryPanel(HostListActivity a,View ambient,float unit,int side,Actions actions) {
        super(a);activity=a;this.unit=unit;this.actions=actions;
        settings=new Settings(a);accent=settings.palette().light;
        wall=new GameBackdrop(a,ambient);
        int screen=getResources().getDisplayMetrics().widthPixels;
        shelf=new HomeRail(a,unit,side,true);
        rail=shelf.row;
        addView(shelf,F,shelf.railHeight());

        hero=new LinearLayout(a);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(side,0,side,0);
        int width=Math.min(screen-2*side,d(535));
        source=label("",14,0xfff0f4ff);
        source.setShadowLayer(d(5),0,1,Color.BLACK);
        hero.addView(source,width,d(26));
        title=label("",37,WHITE);
        title.setTypeface(Typeface.create("sans-serif-light",0));
        title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);
        title.setAutoSizeTextTypeUniformWithConfiguration(d(20),d(37),2,android.util.TypedValue.COMPLEX_UNIT_PX);
        title.setShadowLayer(d(8),0,d(1),0x99000516);
        hero.addView(title,width,d(57));
        hint=label("",15,0xffe0e5eb);
        hint.setMaxLines(2);
        hint.setShadowLayer(d(5),0,1,Color.BLACK);
        hero.addView(hint,width,d(40));
        hero.addView(new Space(a),1,d(33));
        LinearLayout row=new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        play=pill(a,"Play Game",this::activate);
        play.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,d(16));
        homeButton(play);
        row.addView(play,d(202),d(46));
        row.addView(new Space(a),d(10),1);
        pc=label("",14,WHITE);pc.setSingleLine();pc.setEllipsize(TextUtils.TruncateAt.END);
        leading(pc,R.drawable.ic_console_display,19,WHITE,9);
        pc.setPadding(d(20),0,d(20),0);
        pc.setGravity(Gravity.CENTER);
        pc.setBackground(states(a,0x32ffffff,40));
        interactive(pc);MenuFeedback.click(pc,actions::computers);
        bindPc=pill(a,"Link library",actions::bind);
        homeButton(bindPc);
        row.addView(bindPc,d(140),d(46));
        LinearLayout.LayoutParams pcParams=new LinearLayout.LayoutParams(W,d(46));
        pcParams.leftMargin=d(5);
        row.addView(pc,pcParams);
        row.setClipChildren(false);
        hero.addView(row,F,d(51));
        LayoutParams hp=new LayoutParams(F,W,Gravity.BOTTOM);
        hp.bottomMargin=d(85);
        addView(hero,hp);
    }
    void setActive(boolean value) {
        active=value;
        if(!active){cancelReveal();wall.show("",null);}
    }
    void refreshTheme() {
        accent=settings.palette().light;
        if(rail.getChildCount()>selected)rail.getChildAt(selected).invalidate();
    }
    void hideBackground(){covered=true;cancelReveal();wall.clear();}
    void restoreBackground(){
        covered=false;
        if(active && !entries.isEmpty()){describe();feature(entries.get(selected));}
    }
    boolean railFocused(){return rail.hasFocus();}
    void artReady(String tag) {
        if(active && !entries.isEmpty() && tag.equals(entries.get(selected).hero))feature(entries.get(selected));
    }
    void release() {
        setActive(false);wall.clear();
        version++;
        worker.shutdownNow();
        covers.evictAll();
    }
    void setNote(String message){note=message;describe();}
    void show(HomeLibrary.Shelf library,String computer,boolean ready,String message,boolean focus) {
        String previous=peer.equals(library.peer)&&!entries.isEmpty()?entries.get(selected).key:"";
        peer=library.peer;online=ready;note=message;
        pc.setText(computer);
        pc.setContentDescription("Choose computer, "+computer);
        recent=HomeLibrary.recent(activity);
        entries=library.sorted(recent);
        int initial=0;
        for(int i=0;i<entries.size();i++) {
            String key=entries.get(i).key;
            if(key.equals(previous)){initial=i;break;}
            if(initial==0 && HomeLibrary.valid(key))initial=i;
        }
        if((previous.isEmpty() || (previous.equals(HomeLibrary.DESKTOP) && rail.getChildCount()==1)) && !library.titles.isEmpty())initial=library.big?2:1;
        selected=initial;
        int epoch=++version;
        feature(entries.get(selected));
        shelf.reset();
        for(int i=0;i<entries.size();i++) {
            final int index=i;
            HomeLibrary.Entry e=entries.get(i);
            Card card=new Card(e);
            card.setOnFocusChangeListener((v,has)->{if(has)select(index);});
            MenuFeedback.click(card,()->{
                select(index);
                activate();
            });
            card.setSelected(i==selected);
            shelf.addCard(card);
            if(!e.cover.isEmpty())worker.execute(()->{
                if(epoch!=version)return;
                Bitmap small=load(e.cover,false);
                post(()->{if(epoch==version && small!=null) {
                    card.fallback.setVisibility(GONE);
                    card.image.setImageBitmap(small);
                }});
            });
        }
        describe();
        shelf.position(selected,false);
        if(focus)focusSelection();
        int initialSelection=selected;
        androidx.core.view.OneShotPreDrawListener.add(rail,()->{
            if(epoch==version && initialSelection==selected)shelf.position(selected,false);
        });
    }
    private Bitmap load(String tag,boolean large) {
        String key=tag+(large?"+":"-");
        Bitmap b=covers.get(key);
        if(b!=null)return b;
        b=decode(activity,tag,large);
        if(b!=null && b.getWidth()<=420 && b.getHeight()<=630)covers.put(key,b);
        return b;
    }
    static Bitmap decode(android.content.Context activity,String tag,boolean large) {
        String path=HomeLibrary.file(activity,tag).getPath();
        BitmapFactory.Options o=new BitmapFactory.Options();
        o.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(path,o);
        if(o.outWidth<1 || o.outHeight<1 || o.outWidth>(large?1920:420) || o.outHeight>(large?1080:630))return null;
        if(large && (o.outWidth>o.outHeight*6 || o.outHeight>o.outWidth*3))return null;
        o.inJustDecodeBounds=false;
        o.inSampleSize=large?1:2;
        return BitmapFactory.decodeFile(path,o);
    }
    void focusSelection(){if(rail.getChildCount()>selected)rail.getChildAt(selected).requestFocusFromTouch();}
    private void describe() {
        if(entries.isEmpty())return;
        HomeLibrary.Entry e=entries.get(selected);
        boolean desktop=e.key.equals(HomeLibrary.DESKTOP), big=e.key.equals(HomeLibrary.BIG);
        shelf.caption(e.source,e.title);
        source.setTextColor(online?0xff9ff2cb:SOFT);
        source.setText((online?"●   Online":"●   Offline")+(recent.indexOf(e.key)==0?"   |   Last played":""));
        title.setText(e.title);
        boolean bind=needsBinding() && !"Checking Companion…".equals(note);
        bindPc.setVisibility(bind && online?VISIBLE:GONE);
        pc.setMaxWidth(d(bind?160:300));
        boolean wake=!online && HostExtras.saved(activity,peer);
        hint.setCompoundDrawablesRelative(null,null,null,null);
        boolean stats=online && !bind && note.isEmpty() && !desktop && !big;
        if(stats){hint.setShadowLayer(0,0,0,0);streamInfo(hint,settings);}
        else hint.setShadowLayer(d(5),0,1,Color.BLACK);
        if(!stats)hint.setText(!online?(wake?"Wake this computer first.":"Refresh Computers when your PC is online."):
                bind?"Confirm this PC for games in your existing Companion pairing.":
                !note.isEmpty()?note:desktop?"Connect without launching a game.":
                "Open Steam’s controller interface on this PC.");
        play.setText(!online?(wake?"Wake PC":"Computers"):desktop?"Connect":big?"Open Steam":"Play Game");
    }
    private boolean needsBinding() {
        return DualSenseLink.permitted(activity,peer) && !HomeLibrary.bound(activity,peer);
    }
    private void activate() {
        if(entries.isEmpty())return;
        if(!online && !HostExtras.saved(activity,peer)){actions.computers();return;}
        actions.start(entries.get(selected).key);
    }
    private void select(int index) {
        if(index<0 || index>=entries.size())return;
        if(index!=selected) {
            int direction=Integer.compare(index,selected);
            rail.getChildAt(selected).setSelected(false);
            selected=index;
            rail.getChildAt(selected).setSelected(true);
            describe();revealDetails(hero,direction);
            shelf.position(selected,true);
            cancelReveal();
            wall.drift(direction);
            postDelayed(reveal,180);
        }
    }
    void arrive(int direction) {
        glide(shelf,direction);
        revealDetails(hero,direction);
    }
    private void feature(HomeLibrary.Entry entry) {
        removeCallbacks(reveal);
        int request=++artRequest;
        if(covered || !active || !settings.gameArtwork()){wall.clear();return;}
        if(entry.cover.isEmpty() && entry.hero.isEmpty()){wall.show(entry.key,null);return;}
        worker.execute(()->{
            if(request!=artRequest)return;
            String tag=entry.hero;
            Bitmap art=tag.isEmpty() || !HomeLibrary.file(activity,tag).isFile()?null:load(tag,true);
            if(art==null && !entry.cover.isEmpty()){tag=entry.cover;art=load(tag,true);}
            Bitmap result=art;
            String name=tag;
            post(()->{if(active && request==artRequest)wall.show(name,result);});
        });
    }
    boolean key(int k,View focused,View tab) {
        if(focused==null){focusSelection();return true;}
        if(focused instanceof Card){
            if(k==KeyEvent.KEYCODE_DPAD_LEFT || k==KeyEvent.KEYCODE_DPAD_RIGHT) {
                select(selected+(k==KeyEvent.KEYCODE_DPAD_LEFT?-1:1));focusSelection();return true;
            }
            if(k==KeyEvent.KEYCODE_DPAD_UP){tab.requestFocusFromTouch();return true;}
            if(k==KeyEvent.KEYCODE_DPAD_DOWN){play.requestFocusFromTouch();return true;}
        } else if((focused==pc||focused==play||focused==bindPc) && k==KeyEvent.KEYCODE_DPAD_UP ||
                focused.getParent()==tab.getParent() && k==KeyEvent.KEYCODE_DPAD_DOWN) {
            focusSelection();return true;
        }
        return false;
    }
    /** Small, deterministic cover for games with no library art. Drawn once per display list. */
    private final class Cover extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.DITHER_FLAG);
        private final Path hills=new Path();
        private final Shader sky, sun, shade;
        private final float x,y,r;
        private final int seed;
        Cover(int seed) {
            super(activity);
            this.seed=seed;
            Random random=new Random(seed);
            int[] dyes={0xff47bffa,0xff9587ff,0xff19ddca,0xffff674e,0xffffa44e,0xfffc69bc,0xff9cc8f9};
            int dye=dyes[Math.floorMod(seed,dyes.length)];
            int dark=androidx.core.graphics.ColorUtils.blendARGB(0xff080c22,dye,.22f);
            x=15+70*random.nextFloat();y=49+26*random.nextFloat();r=20+26*random.nextFloat();
            sky=new RadialGradient(x,y,105,new int[]{0xffffefdb,dye,dark,0xff090e22},
                    new float[]{0,.31f,.8f,1},Shader.TileMode.CLAMP);
            sun=new LinearGradient(x,y-r,x,y+r,0xfff9f8ff,dye,Shader.TileMode.CLAMP);
            shade=new LinearGradient(0,62,0,139,0x00101526,0xee070d1b,Shader.TileMode.CLAMP);
            for(int i=0;i<3;i++){
                float base=55+i*22;
                float slope=random.nextBoolean()?24:-24;
                hills.moveTo(0,base+slope);
                hills.cubicTo(47,base-slope,69,base+slope,100,base-slope);
                hills.lineTo(100,150);hills.lineTo(0,150);hills.close();
            }
        }
        @Override protected void onDraw(Canvas c) {
            c.save();c.scale(getWidth()/100f,getHeight()/150f);
            p.setShader(sky);c.drawRect(0,0,100,150,p);
            p.setShader(sun);c.drawCircle(x,y,r,p);p.setShader(null);
            p.setColor(0xa0ffffff);
            for(int i=0;i<14;i++)c.drawCircle(Math.floorMod(seed+37*i,100),Math.floorMod(seed+23*i,49),.52f,p);
            p.setColor(0xaf0a142a);c.drawPath(hills,p);
            p.setShader(shade);c.drawRect(0,0,100,150,p);
            p.setShader(null);c.restore();
        }
    }
    class Card extends FrameLayout {
        final ImageView image;
        final LinearLayout fallback;
        Card(HomeLibrary.Entry e) {
            super(activity);
            setFocusable(true);setDefaultFocusHighlightEnabled(false);
            setContentDescription(e.title);
            boolean shortcut=!HomeLibrary.valid(e.key);
            FrameLayout content=new FrameLayout(activity);
            int[] colors={0xff2061bd,0xff693fb2,0xff107b86,0xffad4f45,0xff4864a1,0xff485288};
            int accent=shortcut?(e.key.equals(HomeLibrary.BIG)?0xff124467:0xff1d2639):
                    colors[Math.floorMod(e.key.hashCode(),colors.length)];
            GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{accent,0xff111e38});
            bg.setCornerRadius(d(12));
            content.setBackground(bg);content.setClipToOutline(true);
            addView(content,F,F);
            fallback=new LinearLayout(activity);
            fallback.setOrientation(LinearLayout.VERTICAL);
            fallback.setGravity(shortcut?Gravity.CENTER:Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
            if(!shortcut && e.cover.isEmpty())content.addView(new Cover(e.key.hashCode()),F,F);
            ImageView icon=new ImageView(activity);
            icon.setImageResource(e.key.equals(HomeLibrary.DESKTOP)?R.drawable.ic_console_display:R.drawable.ic_console_pad);
            icon.setColorFilter(WHITE);
            if(shortcut)fallback.addView(icon,d(41),d(41));
            else {
                StringBuilder initials=new StringBuilder();
                for(String part:e.title.split("\\s+")) {
                    if(!part.isEmpty())initials.appendCodePoint(part.codePointAt(0));
                    if(initials.length()>=2)break;
                }
                TextView mono=label(initials.toString().toUpperCase(Locale.ROOT),34,0xf0ffffff);
                mono.setGravity(Gravity.CENTER);
                mono.setShadowLayer(d(5),0,d(1),0xaa030812);
                mono.setTypeface(Typeface.create("sans-serif-black",Typeface.ITALIC));
                mono.setLetterSpacing(-.04f);
                mono.setSingleLine();
                fallback.addView(mono,F,d(42));
            }
            TextView text=label(e.key.equals(HomeLibrary.BIG)?"Big Picture":e.title,13,WHITE);
            text.setGravity(Gravity.CENTER);text.setMaxLines(2);text.setEllipsize(TextUtils.TruncateAt.END);
            text.setAutoSizeTextTypeUniformWithConfiguration(d(9),d(13),1,android.util.TypedValue.COMPLEX_UNIT_PX);
            text.setPadding(d(5),0,d(5),d(7));
            if(!shortcut)fallback.addView(text,F,d(38));
            content.addView(fallback,F,F);
            image=new ImageView(activity);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            content.addView(image,F,F);
        }
        final HomeRail.Edge edge=new HomeRail.Edge();
        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            if(isFocused() && isSelected())edge.light();
            invalidate();
        }
        @Override protected void dispatchDraw(Canvas c) {
            super.dispatchDraw(c);
            if(isSelected()) {
                int gap=d(2.5f);
                edge.draw(c,this,-gap,-gap,getWidth()+gap,getHeight()+gap,d(14),accent);
            }
        }
    }
}
