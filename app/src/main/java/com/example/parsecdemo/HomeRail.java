package com.example.parsecdemo;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import static com.example.parsecdemo.ConsoleUi.*;

/** One fixed selection point across both home tabs. Layout stays still during animation. */
final class HomeRail extends FrameLayout {
    final LinearLayout row;
    private final HorizontalScrollView scroll;
    private final LinearLayout caption;
    private final TextView badge, title;
    private final int width, height, step, inset;
    private final float unit, collapsed;
    private int selected;
    private ValueAnimator slide;

    private int d(float n){return Math.round(n*unit);}
    HomeRail(Context c,float unit,int side,boolean portrait) {
        super(c);
        this.unit=unit;
        width=d(portrait?98:116);
        height=portrait?width*3/2:width;
        int small=d(portrait?63:72);
        collapsed=(float)small/width;
        // Computer icons include a narrow transparent margin for their focus ring.
        inset=portrait?0:Math.round(width*.05f);
        step=small+d(portrait?8:2);
        int screen=getResources().getDisplayMetrics().widthPixels;
        scroll=new HorizontalScrollView(c) {
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect){return 0;}
        };
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        scroll.setFocusable(false);
        row=new LinearLayout(c);
        row.setPadding(side-inset,d(12)-inset,screen-side+inset-step,0);
        row.setClipToPadding(false);
        row.setClipChildren(false);
        scroll.addView(row,W,F);
        addView(scroll,F,F);

        caption=new LinearLayout(c);
        caption.setGravity(Gravity.CENTER_VERTICAL);
        badge=text(c,"",11,0xff101522);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_PX,d(11));
        badge.setGravity(Gravity.CENTER);
        badge.setTypeface(Typeface.create("sans-serif-medium",0));
        badge.setPadding(d(7),0,d(7),0);
        badge.setBackground(shape(c,0xf0ffffff,3,0));
        caption.addView(badge,W,d(19));
        title=text(c,"",16,WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX,d(16));
        title.setTypeface(Typeface.create("sans-serif-light",0));
        title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);
        title.setShadowLayer(d(5),0,d(1),Color.BLACK);
        caption.addView(title,W,F);
        caption.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        int left=side+width-2*inset+d(10);
        LayoutParams cp=new LayoutParams(screen-side-left,d(32));
        cp.leftMargin=left;
        cp.topMargin=d(portrait?18:14)+Math.round(height*collapsed)-inset;
        addView(caption,cp);
        scroll.setOnScrollChangeListener((v,x,y,ox,oy)->caption.setTranslationX(selected*step-x));
    }
    int railHeight(){return height+d(24)-2*inset;}
    void caption(String type,String text) {
        badge.setVisibility(type.isEmpty()?GONE:VISIBLE);
        badge.setText(type);
        title.setPadding(type.isEmpty()?0:d(7),0,0,0);
        title.setText(text);
    }
    void reset(){
        if(slide!=null)slide.cancel();
        row.removeAllViews();
    }
    void addCard(View card){
        card.setPivotX(0);card.setPivotY(0);
        card.setScaleX(collapsed);card.setScaleY(collapsed);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(width,height);
        lp.rightMargin=step-width;
        row.addView(card,lp);
    }
    // Keep a tapped PC moving from its actual on-screen position across a recency sort.
    record Pose(float x,float scale) {}
    Pose pose(View v){return new Pose(v.getX()-scroll.getScrollX(),v.getScaleX());}
    void restore(int i,Pose pose) {
        View card=row.getChildAt(i);
        card.setScaleX(pose.scale);card.setScaleY(pose.scale);
        card.setTranslationX(pose.x+scroll.getScrollX()-card.getLeft());
    }
    void position(int index,boolean animate) {
        if(slide!=null)slide.cancel();
        selected=index;
        int target=index*step,start=scroll.getScrollX();
        if(!animate || !ValueAnimator.areAnimatorsEnabled()) {
            arrange(null,null,1,target);
            return;
        }
        int n=row.getChildCount();
        float[] sizes=new float[n], offsets=new float[n];
        for(int i=0;i<n;i++){
            sizes[i]=row.getChildAt(i).getScaleX();
            offsets[i]=row.getChildAt(i).getTranslationX();
        }
        appear(caption);
        slide=ValueAnimator.ofFloat(0,1);
        slide.setDuration(330);
        slide.setInterpolator(new android.view.animation.PathInterpolator(.22f,.74f,.19f,1));
        slide.addUpdateListener(anim->{
            float t=(float)anim.getAnimatedValue();
            arrange(sizes,offsets,t,Math.round(start+(target-start)*t));
        });
        slide.start();
    }
    private void arrange(float[] sizes,float[] offsets,float t,int offset) {
        for(int i=0;i<row.getChildCount();i++) {
            View card=row.getChildAt(i);
            float scale=i==selected?1:collapsed;
            float dx=i>selected?width*(1-collapsed):0;
            if(sizes!=null) {
                scale=sizes[i]+(scale-sizes[i])*t;
                dx=offsets[i]+(dx-offsets[i])*t;
            }
            // Add a small settle only to the expanding tile. Keep scroll geometry monotonic.
            if(sizes!=null && i==selected && t>.78f && t<1)
                scale+=.043f*(float)Math.sin(Math.PI*(t-.78f)/.22f);
            card.setAlpha(.78f+.22f*Math.max(0,Math.min(1,(scale-collapsed)/(1-collapsed))));
            card.setScaleX(scale);card.setScaleY(scale);
            card.setTranslationX(dx);
        }
        scroll.scrollTo(offset,0);
        caption.setTranslationX(selected*step-scroll.getScrollX());
    }

    /** A bright first pass settles into a much slower glint on the focused tile. */
    static final class Edge {
        private final Paint line=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix matrix=new Matrix();
        private SweepGradient sheen;
        private int color;
        private long start,checked;
        private boolean moving;
        void light(){start=SystemClock.uptimeMillis();}
        void draw(Canvas c,View card,float left,float top,float right,float bottom,float radius,int accent) {
            float w=right-left;
            line.setStyle(Paint.Style.STROKE);
            if(!card.isFocused()) {
                line.setColor(0xb0e8f1ff);line.setStrokeWidth(w*.012f);
                c.drawRoundRect(left,top,right,bottom,radius,radius,line);
                return;
            }
            if(sheen==null || color!=accent) {
                color=accent;
                int pearl=androidx.core.graphics.ColorUtils.blendARGB(accent,WHITE,.62f);
                sheen=new SweepGradient(0,0,new int[]{pearl,pearl,WHITE,WHITE,pearl,accent,pearl},
                        new float[]{0,.28f,.45f,.50f,.64f,.87f,1});
            }
            long now=SystemClock.uptimeMillis();
            if(checked!=start){
                checked=start;
                moving=new Settings(card.getContext()).menuMotion();
            }
            boolean live=moving && ValueAnimator.areAnimatorsEnabled() && card.hasWindowFocus();
            float t=live?Math.min(1,(now-start)/580f):1;
            float angle=live?(Math.max(0,now-start-580)%7600)*360f/7600f:0;
            float glow=1-t;
            line.setColor((accent&0xffffff)|((int)(51+72*glow)<<24));
            line.setStrokeWidth(w*(.042f+.025f*glow));
            c.drawRoundRect(left,top,right,bottom,radius,radius,line);
            matrix.setRotate(angle+108-145*glow*glow);
            matrix.postScale(w,bottom-top);
            matrix.postTranslate((left+right)/2,(top+bottom)/2);
            sheen.setLocalMatrix(matrix);
            line.setColor(WHITE);line.setShader(sheen);
            line.setStrokeWidth(w*.017f);
            c.drawRoundRect(left,top,right,bottom,radius,radius,line);
            line.setShader(null);
            if(t<1)card.postInvalidateOnAnimation();
            else if(live && card.isShown())card.postInvalidateDelayed(50);
        }
    }
}
