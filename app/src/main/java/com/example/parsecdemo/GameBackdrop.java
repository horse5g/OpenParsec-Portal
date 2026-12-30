package com.example.parsecdemo;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import android.widget.FrameLayout;

/** Two full-bleed layers. Crossfade on the compositor, with no per-frame bitmap work. */
final class GameBackdrop extends FrameLayout {
    private Layer front,back;
    private final View ambient;
    private final Dust dust;
    private int direction;
    private String current="";
    GameBackdrop(Context c,View ambient) {
        super(c);
        this.ambient=ambient;
        addView(back=new Layer(c));
        addView(front=new Layer(c));
        addView(dust=new Dust(c));
        setVisibility(GONE);
    }
    Bitmap current(String hero,String cover){
        return !current.isEmpty() && (current.equals(hero) || current.equals(cover))?front.image:null;
    }
    void drift(int step) {
        direction=step;
        if(front.image!=null && motion())front.move(-step*.011f*getWidth(),1.032f,370);
    }
    private boolean motion(){
        return new Settings(getContext()).menuMotion() && android.animation.ValueAnimator.areAnimatorsEnabled();
    }
    void clear() {
        direction=0;
        dust.setVisibility(GONE);
        current="";
        ambient.setVisibility(VISIBLE);
        for(Layer v:new Layer[]{front,back}) {
            v.stop();
            v.setAlpha(0);
            v.image=null;
            v.invalidate();
        }
        setVisibility(GONE);
    }
    void show(String key,Bitmap image) {
        if(image==null) {
            if(current.isEmpty())return;
            current="";
            ambient.setVisibility(VISIBLE);
            front.stop();
            back.stop();
            back.animate().alpha(0f).setDuration(300).start();
            front.animate().alpha(0f).setDuration(300).withEndAction(this::clear).start();
            return;
        }
        if(current.equals(key)){
            if(motion())front.move(0,1,650);
            direction=0;
            return;
        }
        current=key;
        setVisibility(VISIBLE);
        front.stop();
        back.stop();
        // During fast repeats, replace the less visible layer.
        if(front.getAlpha()>=.5f || back.image==null) {
            Layer previous=front;front=back;back=previous;
        }
        front.bringToFront();
        dust.bringToFront();
        front.setAlpha(0f);
        Settings settings=new Settings(getContext());
        front.tint=settings.palette().deep;
        boolean move=motion();
        dust.setVisibility(move && settings.artParticles()?VISIBLE:GONE);
        front.setTranslationX(move?direction*.012f*getWidth():0);
        direction=0;
        front.setScaleX(move?1.045f:1);front.setScaleY(move?1.045f:1);
        if(move)front.move(0,1,1350);
        front.image=image;
        front.invalidate();
        if(back.image!=null && !ambient.isShown())back.setAlpha(1f);
        front.animate().alpha(1f).setDuration(430).withEndAction(()->{
            // Stop the ambient particle animation while a painting covers it.
            if(isShown())ambient.setVisibility(INVISIBLE);
            back.setAlpha(0f);
            back.image=null;
            back.invalidate();
        }).start();
    }
    // Draw only when art is visible and the user explicitly enables this layer.
    private static final class Dust extends View {
        private final Paint fleck=new Paint(Paint.ANTI_ALIAS_FLAG);
        Dust(Context c){super(c);setVisibility(GONE);}
        @Override protected void onDraw(Canvas c) {
            if(!isShown() || !hasWindowFocus() || !android.animation.ValueAnimator.areAnimatorsEnabled())return;
            double time=android.os.SystemClock.uptimeMillis()*.001;
            float w=getWidth(),h=getHeight();
            for(int i=0;i<34;i++){
                double t=(i*.617+time*(.018+.003*(i%4)))%1;
                float x=(float)(w*((i*.38197)%1+.018*Math.sin(time*.38+i)));
                fleck.setColor(0xffe9f4ff);
                fleck.setAlpha((int)((50+17*(i%5))*Math.sin(t*Math.PI)));
                c.drawCircle(x,(float)(h*(1-t)),h*(.00085f+.00047f*(i%4)),fleck);
            }
            postInvalidateDelayed(50);
        }
        @Override public void onWindowFocusChanged(boolean focused){
            super.onWindowFocusChanged(focused);
            if(focused)invalidate();
        }
    }
    static final class Layer extends View {
        void move(float x,float scale,int duration){
            if(settle!=null)settle.cancel();
            settle=android.animation.ObjectAnimator.ofPropertyValuesHolder(this,
                    android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_X,x),
                    android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X,scale),
                    android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y,scale));
            settle.setDuration(duration);
            settle.setInterpolator(new android.view.animation.DecelerateInterpolator(1.75f));
            settle.start();
        }
        android.animation.ObjectAnimator settle;
        void stop() {
            animate().cancel();
            if(settle!=null){settle.cancel();settle=null;}
        }
        Bitmap image;
        int tint;
        final Paint p=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.DITHER_FLAG);
        final RectF dst=new RectF();
        Layer(Context c){super(c);}
        @Override protected void onDraw(Canvas c) {
            if(image==null)return;
            int w=getWidth(),h=getHeight();
            float aspect=(float)image.getWidth()/image.getHeight();
            boolean portrait=aspect<1.15f;
            float width=portrait?w*.54f:Math.max(w,h*aspect);
            float height=Math.max(h,width/aspect);
            width=height*aspect;
            float x=portrait?w*.73f-width*.5f:(w-width)*.39f;
            float y=(h-height)*(portrait?.37f:.5f);
            dst.set(x,y,x+width,y+height);
            c.drawColor(0xff061121);
            c.drawBitmap(image,null,dst,p);
            // Portrait-only titles dissolve into the same dark palette at their left edge.
            p.setShader(portrait?
                new LinearGradient(x,0,x+width*.54f,0,0xff061121,0x00061121,Shader.TileMode.CLAMP):
                new LinearGradient(0,0,w,0,new int[]{0xcf030815,0x88040b18,0x18051220,0x15071323},
                    new float[]{0,.30f,.68f,1},Shader.TileMode.CLAMP));
            c.drawRect(0,0,w,h,p);
            if(portrait) {
                p.setShader(new RadialGradient(x,h*.34f,w*.56f,
                        (tint&0xffffff)|0x55000000,0x00061121,Shader.TileMode.CLAMP));
                c.drawRect(0,0,w,h,p);
            }
            p.setShader(new LinearGradient(0,0,0,h,
                    new int[]{0x9f020713,0x55020713,0x08020713,0x30030812,0xd0020712},
                    new float[]{0,.21f,.45f,.67f,1},Shader.TileMode.CLAMP));
            c.drawRect(0,0,w,h,p);
            p.setShader(null);
        }
    }
}
