package com.example.parsecdemo;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.lang.ref.WeakReference;
import java.util.function.LongSupplier;
import static com.example.parsecdemo.ConsoleUi.*;

/** A short-lived layer above the decoder and below the stream controls. */
final class ConnectionScene extends FrameLayout {
    // Only hand off art for the launch that requested it. No bitmaps in the activity intent.
    private record Artwork(String peer,HomeLibrary.Entry entry,WeakReference<Bitmap> image){}
    private static Artwork pending;
    static void clearOffer(){pending=null;}
    static void offer(String peer,HomeLibrary.Entry entry,Bitmap image){
        pending=new Artwork(peer,entry,new WeakReference<>(image));
    }
    private final String host;
    private final Settings settings;
    private TextView status;
    private LongSupplier frames;
    private long initial,deadline;
    private final Runnable check=this::checkFrame;
    private final boolean motion;

    ConnectionScene(Context c,String peer,String name,String key){
        super(c);
        settings=new Settings(c);
        motion=settings.menuMotion() && ValueAnimator.areAnimatorsEnabled();
        host=TextUtils.isEmpty(name)?"OpenParsec":name;
        Artwork art=pending;
        pending=null;
        build(art!=null && art.peer.equals(peer) && art.entry.key.equals(key)?art:null);
        showStatus("Connecting…");
    }
    private void build(Artwork art){
        Context c=getContext();
        FlowBackdrop flow=new FlowBackdrop(c);
        addView(flow,F,F);
        if(art!=null && settings.gameArtwork()){
            GameBackdrop.Layer layer=new GameBackdrop.Layer(c);
            layer.tint=settings.palette().deep;
            addView(layer,F,F);
            Bitmap cached=art.image.get();
            if(cached!=null){
                layer.image=cached;
                flow.setVisibility(GONE);
            }else if(!art.entry.hero.isEmpty() || !art.entry.cover.isEmpty()){
                // An immediate launch can beat the delayed background reveal.
                Context app=c.getApplicationContext();
                new Thread(()->{
                    Bitmap hero=art.entry.hero.isEmpty()?null:GameLibraryPanel.decode(app,art.entry.hero,true);
                    Bitmap result=hero!=null || art.entry.cover.isEmpty()?hero:
                            GameLibraryPanel.decode(app,art.entry.cover,true);
                    if(result==null)return;
                    post(()->{
                        if(layer.getParent()!=this)return;
                        layer.image=result;
                        layer.invalidate();
                        layer.setAlpha(0);
                        layer.animate().alpha(1).setDuration(260).withEndAction(()->flow.setVisibility(GONE)).start();
                    });
                },"Launch artwork").start();
            }
            if(motion)layer.move(0,1.07f,1600);
        }
        View shade=new View(c);
        shade.setBackgroundColor(0x39020a19);
        addView(shade,F,F);
        LayoutParams clock=new LayoutParams(W,W,Gravity.TOP|Gravity.END);
        clock.rightMargin=dp(c,46);clock.topMargin=dp(c,24);
        addView(new ConsoleStatus(c),clock);
        LinearLayout info=new LinearLayout(c);
        info.setOrientation(LinearLayout.VERTICAL);
        float width=getResources().getDisplayMetrics().widthPixels;
        info.setPadding((int)(width*.09f),0,(int)(width*.09f),0);
        TextView caption=text(c,art==null?"OpenParsec":host,15,settings.palette().light);
        leading(caption,R.drawable.ic_console_display,19,settings.palette().light,10);
        caption.setGravity(Gravity.CENTER_VERTICAL);
        caption.setSingleLine();caption.setEllipsize(TextUtils.TruncateAt.END);
        if(art!=null || !host.equals("OpenParsec"))info.addView(caption,F,dp(c,34));
        TextView title=text(c,art==null?host:art.entry.title,36,WHITE);
        title.setTypeface(Typeface.create("sans-serif-light",0));
        title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(title,F,dp(c,60));
        status=text(c,"",16,SOFT);
        info.addView(status,F,W);
        LayoutParams lp=new LayoutParams(F,W,Gravity.BOTTOM);
        // Keep the title close to its home-screen baseline during the crossfade.
        lp.bottomMargin=(int)(getResources().getDisplayMetrics().heightPixels*.29f);
        addView(info,lp);
        if(motion)revealDetails(info,1);
    }
    void showStatus(String message){
        cancel();
        if(status==null)build(null);
        status.setText(message);
        setVisibility(VISIBLE);
        setScaleX(1);setScaleY(1);setAlpha(1);
    }
    void revealWhenReady(LongSupplier frames,long initial){
        cancel();
        this.frames=frames;
        this.initial=initial;
        deadline=SystemClock.uptimeMillis()+1500;
        checkFrame();
    }
    private void checkFrame(){
        if(frames==null)return;
        if(frames.getAsLong()<=initial && SystemClock.uptimeMillis()<deadline){
            postDelayed(check,20);
            return;
        }
        frames=null;
        float scale=motion?1.035f:1f;
        animate().scaleX(scale).scaleY(scale).alpha(0).setDuration(motion?195:0)
                .withEndAction(this::clear).start();
    }
    private void cancel(){
        removeCallbacks(check);
        frames=null;
        animate().cancel();
    }
    private void clear(){
        setVisibility(GONE);
        removeAllViews();
        status=null;
    }
    @Override protected void onDetachedFromWindow(){
        cancel();
        super.onDetachedFromWindow();
    }
}
