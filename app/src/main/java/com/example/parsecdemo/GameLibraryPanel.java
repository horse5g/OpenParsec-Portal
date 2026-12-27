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
    private final HorizontalScrollView scroll;
    private final LinearLayout rail,hero;
    private final TextView source,title,hint,play,pc,bindPc;
    final GameBackdrop wall;
    private final LinearLayout caption;
    private final TextView badge,captionTitle;
    private final int step,large,small;
    private android.animation.ValueAnimator slide;
    private volatile int artRequest;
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
        large=d(78);small=d(49);step=small+d(6);
        int screen=getResources().getDisplayMetrics().widthPixels;
        scroll=new HorizontalScrollView(a) {
            // The selected cover owns a fixed screen position, including at the ends.
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect){return 0;}
        };
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        scroll.setFocusable(false);
        rail=new LinearLayout(a);
        rail.setPadding(side,d(12),screen-side-step,0);
        rail.setClipToPadding(false);
        rail.setClipChildren(false);
        scroll.addView(rail,W,F);
        addView(scroll,F,d(140));

        caption=new LinearLayout(a);
        caption.setGravity(Gravity.CENTER_VERTICAL);
        badge=label("",11,0xff101522);
        badge.setGravity(Gravity.CENTER);
        badge.setTypeface(Typeface.create("sans-serif-medium",0));
        badge.setPadding(d(7),0,d(7),0);
        badge.setBackground(shape(a,0xf0ffffff,3,0));
        caption.addView(badge,W,d(19));
        caption.addView(new Space(a),d(7),1);
        captionTitle=label("",16,WHITE);
        captionTitle.setTypeface(Typeface.create("sans-serif-light",0));
        captionTitle.setSingleLine();captionTitle.setEllipsize(TextUtils.TruncateAt.END);
        captionTitle.setShadowLayer(d(5),0,d(1),Color.BLACK);
        caption.addView(captionTitle,W,F);
        LayoutParams cp=new LayoutParams(screen-2*side-large-d(10),d(32));
        cp.leftMargin=side+large+d(10);cp.topMargin=d(91);
        addView(caption,cp);
        scroll.setOnScrollChangeListener((v,x,y,ox,oy)->caption.setTranslationX(selected*step-x));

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
        play.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,d(15));
        play.setBackground(states(a,0x44ffffff,40));play.setTextColor(WHITE);
        play.setShadowLayer(d(3),0,1,0x88000000);
        row.addView(play,d(192),d(43));
        row.addView(new Space(a),d(10),1);
        pc=label("",14,WHITE);pc.setSingleLine();pc.setEllipsize(TextUtils.TruncateAt.END);
        leading(pc,R.drawable.ic_console_display,19,WHITE,9);
        pc.setPadding(d(20),0,d(20),0);
        pc.setGravity(Gravity.CENTER);
        pc.setBackground(states(a,0x32ffffff,40));
        interactive(pc);pc.setOnClickListener(v->actions.computers());
        bindPc=pill(a,"Link library",actions::bind);
        bindPc.setBackground(states(a,0x32ffffff,40));bindPc.setTextColor(WHITE);
        row.addView(bindPc,d(140),d(43));
        LinearLayout.LayoutParams pcParams=new LinearLayout.LayoutParams(W,d(43));
        pcParams.leftMargin=d(5);
        row.addView(pc,pcParams);
        hero.addView(row,F,d(51));
        LayoutParams hp=new LayoutParams(F,W,Gravity.BOTTOM);
        hp.bottomMargin=d(85);
        addView(hero,hp);
    }
    void setActive(boolean value) {
        active=value;
        if(!active){artRequest++;wall.clear();}
    }
    void refreshTheme() {
        accent=settings.palette().light;
        if(rail.getChildCount()>selected)rail.getChildAt(selected).invalidate();
    }
    void hideBackground(){covered=true;artRequest++;wall.clear();}
    void restoreBackground(){
        covered=false;
        if(active && !entries.isEmpty()){describe();feature(entries.get(selected));}
    }
    boolean railFocused(){return rail.hasFocus();}
    void artReady(String tag) {
        if(active && !entries.isEmpty() && tag.equals(entries.get(selected).hero))feature(entries.get(selected));
    }
    void release() {
        setActive(false);
        version++;
        worker.shutdownNow();
        covers.evictAll();
    }
    void setNote(String message){note=message;describe();}
    void show(HomeLibrary.Shelf shelf,String computer,boolean ready,String message,boolean focus) {
        String previous=peer.equals(shelf.peer)&&!entries.isEmpty()?entries.get(selected).key:"";
        peer=shelf.peer;online=ready;note=message;
        pc.setText(computer);
        pc.setContentDescription("Choose computer, "+computer);
        recent=HomeLibrary.recent(activity);
        entries=shelf.sorted(recent);
        int initial=0;
        for(int i=0;i<entries.size();i++) {
            String key=entries.get(i).key;
            if(key.equals(previous)){initial=i;break;}
            if(initial==0 && HomeLibrary.valid(key))initial=i;
        }
        if((previous.isEmpty() || (previous.equals(HomeLibrary.DESKTOP) && rail.getChildCount()==1)) && !shelf.titles.isEmpty())initial=shelf.big?2:1;
        selected=initial;
        int epoch=++version;
        feature(entries.get(selected));
        if(slide!=null)slide.cancel();
        rail.removeAllViews();
        for(int i=0;i<entries.size();i++) {
            final int index=i;
            HomeLibrary.Entry e=entries.get(i);
            Card card=new Card(e);
            card.setOnFocusChangeListener((v,has)->{if(has)select(index);});
            card.setOnClickListener(v->{
                select(index);
                activate();
            });
            card.setSelected(i==selected);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(large,d(117));
            lp.rightMargin=step-large;
            rail.addView(card,lp);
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
        position(false);
        if(focus)focusSelection();
        rail.post(()->{if(epoch==version)position(false);});
    }
    private Bitmap load(String tag,boolean large) {
        String key=tag+(large?"+":"-");
        Bitmap b=covers.get(key);
        if(b!=null)return b;
        String path=HomeLibrary.file(activity,tag).getPath();
        BitmapFactory.Options o=new BitmapFactory.Options();
        o.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(path,o);
        if(o.outWidth<1 || o.outHeight<1 || o.outWidth>(large?1920:420) || o.outHeight>(large?1080:630))return null;
        if(large && (o.outWidth>o.outHeight*6 || o.outHeight>o.outWidth*3))return null;
        o.inJustDecodeBounds=false;
        o.inSampleSize=large?1:2;
        b=BitmapFactory.decodeFile(path,o);
        if(b!=null && b.getWidth()<=420 && b.getHeight()<=630)covers.put(key,b);
        return b;
    }
    void focusSelection(){if(rail.getChildCount()>selected)rail.getChildAt(selected).requestFocusFromTouch();}
    private void describe() {
        if(entries.isEmpty())return;
        HomeLibrary.Entry e=entries.get(selected);
        boolean desktop=e.key.equals(HomeLibrary.DESKTOP), big=e.key.equals(HomeLibrary.BIG);
        badge.setText(e.source);
        captionTitle.setText(e.title);
        source.setText((online?"Online":"Offline")+(recent.indexOf(e.key)==0?"   |   Last played":""));
        title.setText(e.title);
        boolean bind=needsBinding();
        bindPc.setVisibility(bind && online?VISIBLE:GONE);
        pc.setMaxWidth(d(bind?160:300));
        boolean wake=!online && HostExtras.saved(activity,peer);
        hint.setText(!online?(wake?"Wake this computer first.":"Refresh Computers when your PC is online."):
                bind?"Confirm this PC for games in your existing Companion pairing.":
                !note.isEmpty()?note:desktop?"Connect without launching a game.":
                big?"Open Steam’s controller interface on this PC.":
                streamSummary());
        play.setText(!online?(wake?"Wake PC":"Computers"):desktop?"Connect":big?"Open Steam":"Play Game");
    }
    private String streamSummary(){
        int height=settings.configResolutionY(),fps=settings.configRefreshRate();
        return (height==0?"Match client":height+"p")+"    ·    "+(fps>0?fps+" Hz":"Auto refresh rate")
                +"    ·    "+(settings.decoderCompatibility()?"Software decoding":"Hardware decoding");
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
            describe();enter(hero,direction);appear(caption);
            feature(entries.get(index));
        }
        position(true);
    }
    private void position(boolean animate) {
        if(slide!=null)slide.cancel();
        int target=selected*step,start=scroll.getScrollX();
        float[] sizes=new float[rail.getChildCount()];
        for(int n=0;n<sizes.length;n++)sizes[n]=rail.getChildAt(n).getScaleX();
        if(!animate) {arrange(sizes,1f,target);return;}
        slide=android.animation.ValueAnimator.ofFloat(0f,1f);
        slide.setDuration(210);
        slide.setInterpolator(new android.view.animation.DecelerateInterpolator());
        slide.addUpdateListener(anim->{
            float t=(float)anim.getAnimatedValue();
            arrange(sizes,t,Math.round(start+(target-start)*t));
        });
        slide.start();
    }
    private void arrange(float[] sizes,float t,int offset) {
        float extra=0f;
        for(int n=0;n<sizes.length;n++) {
            View card=rail.getChildAt(n);
            float target=n==selected?1f:(float)small/large;
            float scale=sizes[n]+(target-sizes[n])*t;
            card.setScaleX(scale);card.setScaleY(scale);
            card.setTranslationX(extra);
            extra+=scale*large-small;
        }
        scroll.scrollTo(offset,0);
        caption.setTranslationX(selected*step-scroll.getScrollX());
    }
    private void feature(HomeLibrary.Entry entry) {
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
            fallback.setGravity(Gravity.CENTER);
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
                mono.setTypeface(Typeface.create("sans-serif-black",Typeface.ITALIC));
                mono.setLetterSpacing(-.04f);
                mono.setSingleLine();
                fallback.addView(mono,F,d(42));
            }
            TextView text=label(e.key.equals(HomeLibrary.BIG)?"Big Picture":e.title,13,WHITE);
            text.setGravity(Gravity.CENTER);text.setMaxLines(2);text.setEllipsize(TextUtils.TruncateAt.END);
            text.setAutoSizeTextTypeUniformWithConfiguration(d(9),d(13),1,android.util.TypedValue.COMPLEX_UNIT_PX);
            text.setPadding(d(4),d(6),d(4),0);
            if(!shortcut)fallback.addView(text,F,d(38));
            content.addView(fallback,F,F);
            image=new ImageView(activity);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            content.addView(image,F,F);
            setPivotX(0);setPivotY(0);
            setScaleX((float)small/large);setScaleY((float)small/large);
        }
        final Paint line=new Paint(Paint.ANTI_ALIAS_FLAG);
        @Override public void setSelected(boolean value) {
            super.setSelected(value);invalidate();
        }
        @Override protected void dispatchDraw(Canvas c) {
            super.dispatchDraw(c);
            if(!isSelected())return;
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(d(1.6f));
            if(isFocused()){
                line.setColor((accent&0xffffff)|0x66000000);
                line.setStrokeWidth(d(4f));
                c.drawRoundRect(-d(2),-d(2),getWidth()+d(2),getHeight()+d(2),d(14),d(14),line);
                line.setStrokeWidth(d(1.6f));
            }
            line.setColor(isFocused()?0xfff4f7ff:0x99ffffff);
            int edge=d(2.5f);
            c.drawRoundRect(-edge,-edge,getWidth()+edge,getHeight()+edge,d(14),d(14),line);
        }
    }
}
