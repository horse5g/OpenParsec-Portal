package com.example.parsecdemo;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import android.widget.FrameLayout;

/** Two full-bleed layers. Crossfade on the compositor, with no per-frame bitmap work. */
final class GameBackdrop extends FrameLayout {
    private Layer front,back;
    private final View ambient;
    private String current="";
    GameBackdrop(Context c,View ambient) {
        super(c);
        this.ambient=ambient;
        addView(back=new Layer(c));
        addView(front=new Layer(c));
        setVisibility(GONE);
    }
    void clear() {
        current="";
        ambient.setVisibility(VISIBLE);
        for(Layer v:new Layer[]{front,back}) {
            v.animate().cancel();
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
            front.animate().cancel();
            back.animate().cancel();
            back.animate().alpha(0f).setDuration(300).start();
            front.animate().alpha(0f).setDuration(300).withEndAction(this::clear).start();
            return;
        }
        if(current.equals(key))return;
        current=key;
        setVisibility(VISIBLE);
        front.animate().cancel();
        back.animate().cancel();
        // During fast repeats, replace the less visible layer.
        if(front.getAlpha()>=.5f || back.image==null) {
            Layer previous=front;front=back;back=previous;
        }
        front.bringToFront();
        front.setAlpha(0f);
        front.tint=new Settings(getContext()).palette().deep;
        front.image=image;
        front.invalidate();
        if(back.image!=null)back.setAlpha(1f);
        front.animate().alpha(1f).setDuration(380).withEndAction(()->{
            // Stop the ambient particle animation while a painting covers it.
            if(isShown())ambient.setVisibility(INVISIBLE);
            back.setAlpha(0f);
            back.image=null;
            back.invalidate();
        }).start();
    }
    private static final class Layer extends View {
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
