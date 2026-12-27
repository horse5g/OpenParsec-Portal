package com.example.parsecdemo;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import java.util.Random;

/** Two slowly moving folds of light. No texture assets or animation thread. */
final class FlowBackdrop extends View {
    private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.DITHER_FLAG);
    private final Paint dust=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path sweep=new Path();
    private final float[] seeds=new float[136*4];
    private final Settings settings;
    private Motion motion;
    private MenuTheme palette;
    private int deep,light,fromDeep,fromLight;
    private long changed,last;
    private float tone,goal,time;
    private boolean visible,moving;
    private Shader sky,edge;

    FlowBackdrop(Context c) {
        super(c);
        settings=new Settings(c);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        Random r=new Random(812);
        for(int i=0;i<seeds.length;i++)seeds[i]=r.nextFloat();
        if(Build.VERSION.SDK_INT>=33) {
            try {motion=new Motion();}
            catch(IllegalArgumentException e){android.util.Log.w("OpenParsecUI","Using canvas backdrop",e);}
        }
        refresh();
    }
    void refresh() {
        moving=settings.menuMotion();
        MenuTheme next=settings.palette();
        if(next!=palette) {
            fromDeep=palette==null?next.deep:deep;
            fromLight=palette==null?next.light:light;
            changed=palette==null?0:SystemClock.uptimeMillis();
            palette=next;
        }
        invalidate();
    }
    void tone(float value){goal=value;invalidate();}
    @Override public void onVisibilityAggregated(boolean v) {
        super.onVisibilityAggregated(v);
        visible=v;
        if(v){last=0;refresh();}
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){sky=null;}

    private void canvasFold(Canvas c,float w,float h,float t,boolean recolor) {
        if(sky==null || recolor) {
            sky=new RadialGradient(w*.87f,h*.37f,w*.76f,
                new int[]{androidx.core.graphics.ColorUtils.blendARGB(0xff070d18,deep,.77f),androidx.core.graphics.ColorUtils.blendARGB(0xff070d18,deep,.20f),0xff050811},
                new float[]{0,.51f,1},Shader.TileMode.CLAMP);
            edge=new LinearGradient(w*.2f,0,w,0,light&0xffffff,light,Shader.TileMode.CLAMP);
        }
        fill.setStyle(Paint.Style.FILL);fill.setShader(sky);fill.setAlpha(255);
        c.drawRect(0,0,w,h,fill);
        fill.setStyle(Paint.Style.STROKE);fill.setShader(edge);
        for(int i=0;i<19;i++){
            float f=i/18f;
            sweep.rewind();
            sweep.moveTo(0,h*.94f);
            sweep.cubicTo(w*.56f,h*(.61f+.17f*f),w*.66f,h*(.85f-.62f*f+.08f*(float)Math.sin(t*.23f)),w*1.1f,h*(.07f+.32f*f));
            fill.setStrokeWidth(i==0?h*.006f:h*.0017f);
            fill.setAlpha(i==0?180:48);
            c.drawPath(sweep,fill);
        }
        fill.setStyle(Paint.Style.FILL);fill.setAlpha(255);
    }

    @Override protected void onDraw(Canvas c) {
        float w=getWidth(),h=getHeight();
        long now=SystemClock.uptimeMillis();
        boolean animate=moving && ValueAnimator.areAnimatorsEnabled();
        float dt=last==0?0:Math.min(.08f,(now-last)*.001f);
        last=now;
        if(animate)time+=dt;
        tone+=animate?(goal-tone)*Math.min(1,dt*5):goal-tone;
        float q=animate?Math.min(1,(now-changed)/340f):1;
        q=q*q*(3-2*q);
        int old=deep,oldLight=light;
        deep=androidx.core.graphics.ColorUtils.blendARGB(fromDeep,palette.deep,q);
        light=androidx.core.graphics.ColorUtils.blendARGB(fromLight,palette.light,q);
        if(Build.VERSION.SDK_INT>=33 && motion!=null && c.isHardwareAccelerated()){
            motion.draw(fill,w,h,time,tone,deep,light);
            c.drawRect(0,0,w,h,fill);
        } else canvasFold(c,w,h,time,old!=deep || oldLight!=light);

        float scale=h/590f;
        for(int i=0;i<seeds.length;i+=4) {
            float d=seeds[i+2],phase=seeds[i+3]*6.283f;
            float u=(seeds[i]+time*(.003f+.008f*d))%1;
            float v=seeds[i+1]+.023f*(float)Math.sin(phase+time*.38f);
            if(i%3==0)v=.82f-.59f*u+.11f*(float)Math.sin(5.4f*u-1.9f+time*.14f)+.30f*(v-.5f);
            float a=(.61f+.39f*(float)Math.sin(phase+time*.85f))*Math.min(1,Math.min(u,1-u)*9);
            float size=scale*(.36f+d*d*d*1.41f);
            dust.setColor(i%12==0?0xffffdeb0:i%8==0?light:0xfff6fbff);
            if(d>.80f) {
                dust.setAlpha((int)(a*11));c.drawCircle(u*w,v*h,size*4,dust);
                dust.setAlpha((int)(a*25));c.drawCircle(u*w,v*h,size*2,dust);
            }
            dust.setAlpha((int)(a*(62+159*d)));c.drawCircle(u*w,v*h,size,dust);
        }
        if(visible && animate)postInvalidateDelayed(q<1 || Math.abs(tone-goal)>.005f?16:32);
    }

    @androidx.annotation.RequiresApi(33)
    private static final class Motion {
        final RuntimeShader shader=new RuntimeShader("""
            uniform float2 extent;
            uniform float time;
            uniform float tone;
            layout(color) uniform half4 ink;
            layout(color) uniform half4 pearl;
            float glow(float d,float width) {
                float n=d/width;
                return 1./(1.+n*n);
            }
            half4 main(float2 pt) {
                float2 uv=pt/extent;
                float x=uv.x,y=uv.y,t=time*.16;
                float3 silk=ink.rgb;
                float3 rim=pearl.rgb;
                float3 white=mix(rim,float3(1.),.69);
                float u=x+.035*sin(.76*t)+tone*.067;
                float arc=.87-.61*u+.108*sin(5.8*u-1.9+.48*sin(t));
                float a=y-arc;
                float b=a+.21*cos(4.7*u+.6+.54*sin(t*.7))-.026;
                float c=a-.30*cos(3.6*u+.52+.34*cos(t*.8));
                float width=.19+.118*sin(5.*u-.12+.47*cos(t*.74));
                float thread=a/width;
                float hot=glow(x-.76-.10*cos(t),.115);
                float3 col=float3(.016,.023,.047);
                col+=silk*(.12*glow(y-.25,.38)+.22*glow(a,.52));
                col+=rim*.095*glow(c,.31);
                col+=silk*glow(thread,.74)*(.20+.54*smoothstep(-.015,.78,-thread));
                col+=rim*glow(thread,.52)*(.045+.029*sin(103.*thread+t));
                col+=silk*glow(b,.14)*(.12+.30*smoothstep(-.002,.023,b));
                col+=rim*(.22*glow(a,.024)+.12*glow(b,.052)+.13*glow(c,.055));
                col+=white*(.69*glow(a,.0022)+.50*glow(b,.0015)+.23*glow(c,.0013));
                col+=rim*hot*(.35*glow(a,.12)+.27*glow(b,.08));
                col*=.16+.84*smoothstep(.12,.78,x);
                col*=.42+.58*smoothstep(.03,.34,y);
                col+=rim*.056*glow(y-.18,.45);
                col*=1.-.78*smoothstep(.59,1.05,y);
                float noise=fract(52.982*fract(dot(pt,float2(.06711056,.00583715))));
                col+=(noise-.5)*.011;
                return half4(half3(clamp(col,0.,1.)),1.);
            }
            """);
        void draw(Paint p,float w,float h,float t,float hue,int deep,int light) {
            shader.setFloatUniform("extent",w,h);
            shader.setFloatUniform("time",t);
            shader.setFloatUniform("tone",hue);
            shader.setColorUniform("ink",deep);
            shader.setColorUniform("pearl",light);
            p.setShader(shader);
        }
    }
}
