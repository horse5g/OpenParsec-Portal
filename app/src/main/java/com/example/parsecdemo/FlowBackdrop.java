package com.example.parsecdemo;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import java.util.Random;

/** Gradient, iridescent folds and drifting motes. All drawing stays behind the menus. */
final class FlowBackdrop extends View {
    private final Paint fill = new Paint(Paint.DITHER_FLAG);
    private final Paint dust = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] seeds = new float[185*4];
    private Motion motion;
    private float hue, goal;
    private boolean visible;
    private final long start=SystemClock.uptimeMillis();
    private long last;

    FlowBackdrop(Context c) {
        super(c);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        Random r=new Random(812);
        for(int i=0;i<seeds.length;i++) seeds[i]=r.nextFloat();
        if (Build.VERSION.SDK_INT>=33) {
            try { motion=new Motion(); }
            catch(IllegalArgumentException e) { android.util.Log.w("OpenParsecUI","Gradient fallback",e); }
        }
    }
    void tone(float value) {
        goal=value;
        if (!ValueAnimator.areAnimatorsEnabled()) hue=goal;
        invalidate();
    }
    @Override public void onVisibilityAggregated(boolean v) {
        super.onVisibilityAggregated(v);
        visible=v;
        if(v) invalidate();
    }
    private void fallback() {
        fill.setShader(new LinearGradient(0,getHeight(),getWidth(),0,
            new int[]{0xff050810,0xff102441,0xff274870,0xff101826},null,Shader.TileMode.CLAMP));
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh) { fallback(); }
    @Override protected void onDraw(Canvas c) {
        float w=getWidth(),h=getHeight();
        long now=SystemClock.uptimeMillis();
        boolean animate=ValueAnimator.areAnimatorsEnabled();
        float t=animate ? (now-start)*.001f : 0;
        hue+=(goal-hue)*Math.min(1,(now-last)*.006f);
        last=now;
        if (motion!=null && c.isHardwareAccelerated()) {
            motion.draw(fill,w,h,t,hue);
        } else if (Build.VERSION.SDK_INT>=33 && motion!=null) fallback();
        c.drawRect(0,0,w,h,fill);
        float scale=h/700f;
        for(int i=0;i<seeds.length;i+=4) {
            float d=seeds[i+2],phase=seeds[i+3]*6.283f;
            float x=(seeds[i]+.013f*(float)Math.cos(phase+t*.25f))*w;
            float y=(1-(seeds[i+1]+t*(.003f+.009f*d))%1)*h;
            float a=(.6f+.4f*(float)Math.sin(phase+t*.85f))*Math.min(1,Math.min(y,h-y)*9/h);
            float size=scale*(.4f+d*d*d*1.75f);
            dust.setColor(i%12==0?0xffffdc99:0xffe9f6ff);
            if(d>.82f) {
                dust.setAlpha((int)(a*12));
                c.drawCircle(x,y,size*3.8f,dust);
                dust.setAlpha((int)(a*24));
                c.drawCircle(x,y,size*2,dust);
            }
            dust.setAlpha((int)(a*(70+154*d)));
            c.drawCircle(x,y,size,dust);
        }
        if(visible && animate) postInvalidateDelayed(38);
    }

    @androidx.annotation.RequiresApi(33)
    private static final class Motion {
        final RuntimeShader shader=new RuntimeShader("""
            uniform float2 extent;
            uniform float time;
            uniform float tone;
            float glow(float value, float width) {
                float n=value/width;
                return 1.0/(1.0+n*n);
            }
            half4 main(float2 pt) {
                float2 uv=pt/extent;
                float x=uv.x, y=uv.y;
                float t=time*.16;
                float u=x+.034*sin(t*.7);
                float arc=.73-.48*u+.102*sin(u*5.8-1.25+.42*sin(t));
                float v=y-arc;
                float s=.12+.115*sin(4.6*u-.73+.46*cos(t*.74));
                float b=v-.04-.20*cos(5.*u+.85+.45*sin(t*.6));
                float a=v-.34*sin(3.9*u+1.04+.32*sin(t));
                float3 tint=mix(float3(.09,.39,1.),float3(.55,.20,1.),tone);
                float3 light=mix(float3(.59,.87,1.),float3(.85,.73,1.),tone);
                float3 col=float3(.018,.029,.062);
                col+=float3(.056,.091,.16)*glow(y-.21,.36);
                col+=tint*(.28*glow(v,.39)+.20*glow(b,.20));
                col+=tint*glow(v,s+.06)*(.36+.64*smoothstep(-.005,s+.02,-v))*.72;
                col+=light*(.13*glow(v,.021)+.56*glow(v,.0023)+.14*glow(b,.045));
                col+=tint*.21*glow(b-.024,.055)*smoothstep(.0,.018,b);
                col+=light*(.40*glow(b,.0012)+.24*glow(a,.0015)+.18*glow(a,.039));
                float thread=(v+.004)/(s+.08);
                col+=light*glow(thread,.46)*(.038+.038*sin(134.*thread+t*.7));
                col+=float3(.5,.74,1.)*.4*glow(v,.17)*glow(x-.79,.12);
                col*=.085+.915*smoothstep(.14,.88,x);
                col*=.34+.66*smoothstep(.04,.35,y);
                col+=float3(.038,.068,.122)*glow(y-.22,.42);
                col*=1.-.80*smoothstep(.56,1.06,y);
                float noise=fract(52.982*fract(dot(pt,float2(.06711056,.00583715))));
                col+=(noise-.5)*.009;
                return half4(half3(clamp(col,0.,1.)),1.);
            }
            """);
        void draw(Paint p,float w,float h,float t,float hue) {
            shader.setFloatUniform("extent",w,h);
            shader.setFloatUniform("time",t);
            shader.setFloatUniform("tone",hue);
            p.setShader(shader);
        }
    }
}
