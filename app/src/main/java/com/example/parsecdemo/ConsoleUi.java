package com.example.parsecdemo;

import android.app.Activity;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.util.TypedValue;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;

final class ConsoleUi {
    static final int WHITE=0xfff8fbff, SOFT=0xffbecbe0, BLUE=0xffa5dcff, INK=0xff111827;
    static final int F=-1,W=-2;
    static int dp(Context c,float n) {return Math.round(n*c.getResources().getDisplayMetrics().density);}
    static void immersive(Activity a) {
        a.getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        a.getWindow().setBackgroundDrawable(new ColorDrawable(0xff080e1a));
    }
    static TextView text(Context c,String s,float size,int color) {
        TextView t=new TextView(c);
        t.setText(s); t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP,size);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setIncludeFontPadding(false);
        return t;
    }
    static GradientDrawable shape(Context c,int color,float radius,int line) {
        GradientDrawable g=new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(c,radius));
        if(line!=0) g.setStroke(dp(c,1.4f),line);
        return g;
    }
    static LinearLayout controlHint(Context c,String label,int... controls) {
        LinearLayout group=new LinearLayout(c);
        group.setGravity(Gravity.CENTER_VERTICAL);
        for(int code:controls)group.addView(new KbmButtonIcon(c,code),dp(c,24),dp(c,24));
        TextView caption=text(c,label,13,SOFT);
        caption.setPadding(dp(c,5),0,dp(c,14),0);
        group.addView(caption,W,W);
        return group;
    }
    static void leading(TextView label,int res,int size,int color,int gap) {
        Context c=label.getContext();
        Drawable glyph=c.getDrawable(res).mutate();
        glyph.setTint(color);
        glyph.setBounds(0,0,dp(c,size),dp(c,size));
        label.setCompoundDrawablesRelative(glyph,null,null,null);
        label.setCompoundDrawablePadding(dp(c,gap));
    }
    static GradientDrawable panel(Context c) {
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xfc233955,0xfc12213a,0xfc0d1527});
        g.setCornerRadius(dp(c,18));
        g.setStroke(dp(c,1),0x55c4deff);
        return g;
    }
    static StateListDrawable states(Context c,int normal,float radius) {
        StateListDrawable s=new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed},shape(c,0x55b6ddff,radius,WHITE));
        s.addState(new int[]{android.R.attr.state_focused},shape(c,0x374685c6,radius,0xf5e6f5ff));
        s.addState(new int[]{android.R.attr.state_selected},shape(c,0x263f94ee,radius,0x488aceff));
        s.addState(new int[0],shape(c,normal,radius,0));
        s.setEnterFadeDuration(100);
        return s;
    }
    static void scale(View v,float to) {
        v.animate().scaleX(to).scaleY(to).setDuration(155).setInterpolator(new DecelerateInterpolator()).start();
    }
    static void interactive(View v) {
        v.setFocusable(true);
        v.setDefaultFocusHighlightEnabled(false);
        v.setOnFocusChangeListener((view,focused)->scale(view,focused?1.045f:1));
        v.setOnTouchListener((view,e)->{
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN) scale(view,.94f);
            if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL)
                scale(view,view.isFocused()?1.045f:1f);
            return false;
        });
    }
    static TextView pill(Context c,String label,Runnable click) {
        TextView v=text(c,label,17,INK);
        v.setTypeface(Typeface.create("sans-serif-medium",0));
        v.setGravity(Gravity.CENTER);
        v.setBackground(primaryStyle(c));
        interactive(v);
        v.setOnClickListener(b->click.run());
        return v;
    }
    static StateListDrawable primaryStyle(Context c) {
        StateListDrawable styles=new StateListDrawable();
        styles.addState(new int[]{android.R.attr.state_pressed},shape(c,BLUE,40,0));
        LayerDrawable focus=new LayerDrawable(new Drawable[]{shape(c,0xff101a2b,40,WHITE),shape(c,WHITE,40,0)});
        int gap=dp(c,4);
        focus.setLayerInset(1,gap,gap,gap,gap);
        styles.addState(new int[]{android.R.attr.state_focused},focus);
        styles.addState(new int[0],shape(c,WHITE,40,0));
        return styles;
    }
    static ImageView icon(Context c,int res,int padding,String label,Runnable action) {
        ImageView v=new ImageView(c);
        v.setImageResource(res);
        v.setImageTintList(android.content.res.ColorStateList.valueOf(WHITE));
        int p=dp(c,padding); v.setPadding(p,p,p,p);
        v.setContentDescription(label);
        if(action!=null) {
            interactive(v);
            v.setBackground(states(c,0,50));
            v.setOnClickListener(i->action.run());
        }
        return v;
    }
    private static final android.view.animation.Interpolator EASE=
            new android.view.animation.PathInterpolator(.18f,.78f,.24f,1);
    static void enter(View v,int direction) {
        v.animate().cancel();
        boolean motion=android.animation.ValueAnimator.areAnimatorsEnabled();
        v.setTranslationY(0);
        v.setTranslationX(motion?direction*dp(v.getContext(),23):0);
        v.setAlpha(motion?.36f:1f);
        if(motion)v.animate().alpha(1).translationX(0).setDuration(280).setInterpolator(EASE).start();
    }
    static void appear(View v) {
        v.animate().cancel();
        v.setTranslationX(0); v.setAlpha(.24f); v.setTranslationY(dp(v.getContext(),8));
        v.animate().alpha(1).translationY(0).setDuration(250).setInterpolator(EASE).start();
    }
    // Some Portal firmware leaves separate dialog windows without focus.
    // Mount the sheet directly above the activity and isolate keyboard focus.
    static final class Sheet extends FrameLayout {
        final Activity activity;
        private final ViewGroup content;
        private final View previous;
        private final ViewGroup base;
        private int focusMode, accessMode, pressedKey;
        Sheet(Context c) {
            super(c);
            activity=(Activity)c;
            content=activity.findViewById(android.R.id.content);
            base=(ViewGroup)content.getChildAt(0);
            previous=activity.getCurrentFocus();
            setBackgroundColor(0x9c020610);
            setOnClickListener(v->dismiss());
        }
        void show(View panel,int width,View initial) {
            if(getParent()!=null || current(activity)!=null) return;
            panel.setClickable(true);
            addView(panel,new FrameLayout.LayoutParams(width,W,Gravity.CENTER));
            focusMode=base.getDescendantFocusability();
            accessMode=base.getImportantForAccessibility();
            base.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            base.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            if(android.os.Build.VERSION.SDK_INT>=33) SettingsPanel.registerBack(this,this::dismiss);
            content.addView(this,F,F);
            initial.requestFocusFromTouch();
            initial.post(()->{if(isShown() && findFocus()==null)initial.requestFocusFromTouch();});
            appear(panel);
        }
        void dismiss() {
            if(getParent()==null)return;
            content.removeView(this);
            base.setDescendantFocusability(focusMode);
            base.setImportantForAccessibility(accessMode);
            if(previous!=null && previous.isShown())previous.requestFocusFromTouch();
        }
        static Sheet current(Activity a) {
            ViewGroup content=a.findViewById(android.R.id.content);
            if(content==null || content.getChildCount()==0)return null;
            View last=content.getChildAt(content.getChildCount()-1);
            return last instanceof Sheet?(Sheet)last:null;
        }
        static boolean handle(Activity a,KeyEvent event) {
            int k=event.getKeyCode();
            if(k!=KeyEvent.KEYCODE_BUTTON_A && k!=KeyEvent.KEYCODE_BUTTON_B &&
                    k!=KeyEvent.KEYCODE_BUTTON_L1 && k!=KeyEvent.KEYCODE_BUTTON_R1) return false;
            Sheet sheet=current(a);
            if(sheet==null)return false;
            if(event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0) sheet.pressedKey=k;
            if(event.getAction()==KeyEvent.ACTION_UP && k==sheet.pressedKey) {
                sheet.pressedKey=0;
                if(k==KeyEvent.KEYCODE_BUTTON_B)sheet.dismiss();
                else if(k==KeyEvent.KEYCODE_BUTTON_A && sheet.findFocus()!=null) sheet.findFocus().performClick();
            }
            return true;
        }
        void prompt(String title,String message,View extra,String action,Runnable onConfirm) {
            LinearLayout panel=new LinearLayout(activity);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setBackground(panel(activity));
            int pad=dp(activity,26);
            panel.setPadding(pad,pad,pad,pad);
            panel.addView(text(activity,title,22,WHITE),F,W);
            TextView desc=text(activity,message,15,SOFT);
            desc.setPadding(0,dp(activity,14),0,dp(activity,20));
            panel.addView(desc,F,W);
            if(extra!=null) panel.addView(extra,F,W);
            LinearLayout row=new LinearLayout(activity);
            row.setGravity(Gravity.CENTER);
            TextView ok=pill(activity,action,()->{dismiss();if(onConfirm!=null)onConfirm.run();});
            TextView cancel=text(activity,"Cancel",16,WHITE);
            cancel.setGravity(Gravity.CENTER);
            cancel.setBackground(states(activity,0x1effffff,32));
            interactive(cancel);
            cancel.setOnClickListener(v->dismiss());
            if(onConfirm!=null) {
                row.addView(cancel,new LinearLayout.LayoutParams(0,dp(activity,46),1));
                row.addView(new Space(activity),dp(activity,14),1);
            }
            row.addView(ok,new LinearLayout.LayoutParams(0,dp(activity,46),1));
            panel.addView(row,F,dp(activity,72));
            show(panel,Math.min(dp(activity,428),getResources().getDisplayMetrics().widthPixels-pad),
                    extra!=null?extra:onConfirm==null?ok:cancel);
        }
    }
    static FrameLayout scene(Activity a,boolean dim) {
        immersive(a);
        FrameLayout root=new FrameLayout(a);
        root.setBackgroundColor(0xff070c18);
        FlowBackdrop back=new FlowBackdrop(a);
        root.addView(back,F,F);
        if(dim) {
            View scrim=new View(a);
            scrim.setBackgroundColor(0xa0091020);
            root.addView(scrim,F,F);
        }
        return root;
    }

    // A tile has its own animated selection ring independent of keyboard focus.
    static final class Tile extends View {
        static final int PC=0,PAD=1,LINK=2,GRAPHICS=3,RETRY=4;
        final int kind, variant;
        final boolean online;
        int accent=BLUE;
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.DITHER_FLAG);
        private final RectF body=new RectF(5,5,95,95);
        private final Path clip=new Path(), pad=new Path();
        private final Shader tint,shine;
        Tile(Context c,int type,int index,boolean live) {
            super(c);
            kind=type; variant=index; online=live;
            int[][] colors={{0xff39caff,0xff125dda,0xff0c246c},{0xff66778c,0xff323c50,0xff141e32},
                {0xff35c9c2,0xff116b80,0xff0e2a4c},{0xff9e8afa,0xff554aaf,0xff262956},
                {0xff517293,0xff274567,0xff121f40},{0xfffd9961,0xffaa455e,0xff512344}};
            int color=kind==PC?(live?(index%3==1?5:index%3==2?3:0):4):kind;
            tint=new LinearGradient(10,2,79,98,colors[color],null,Shader.TileMode.CLAMP);
            shine=new RadialGradient(82,5,96,0x70cfefff,0,Shader.TileMode.CLAMP);
            clip.addRoundRect(body,15,15,Path.Direction.CW);
            pad.moveTo(38,34); pad.cubicTo(28,31,23,47,23,60);
            pad.cubicTo(23,71,31,70,39,59); pad.lineTo(61,59);
            pad.cubicTo(69,70,77,71,77,60); pad.cubicTo(77,47,72,31,62,34);
            pad.cubicTo(55,37,45,37,38,34); pad.close();
            setFocusable(true);
            setDefaultFocusHighlightEnabled(false);
            setScaleX(.81f); setScaleY(.81f);
        }
        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            if(isAttachedToWindow()) scale(this,isPressed()?.88f:isSelected()?1f:.81f);
            invalidate();
        }
        void mark(boolean active,boolean animate) {
            setSelected(active);
            if(!animate) { animate().cancel(); setScaleX(active?1:.81f); setScaleY(active?1:.81f); }
        }
        @Override protected void onDraw(Canvas c) {
            c.save(); c.scale(getWidth()/100f,getHeight()/100f);
            p.setStyle(Paint.Style.FILL); p.setColor(WHITE); p.setShader(tint);
            c.drawRoundRect(body,15,15,p);
            c.save(); c.clipPath(clip);
            p.setShader(shine); c.drawRect(body,p); p.setShader(null);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(.7f);
            for(int i=0;i<19;i++) {
                p.setColor((14+i)<<24|0xd4efff);
                c.drawOval(-50+i,-80+i*2,153+i*2,67+i*1.9f,p);
            }
            c.restore();
            p.setColor(0x42ffffff); p.setStrokeWidth(.85f); c.drawRoundRect(body,15,15,p);
            p.setStrokeWidth(3.3f); p.setStrokeJoin(Paint.Join.ROUND); p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(WHITE);
            if(kind==PC) {
                c.drawRoundRect(25,30,75,62,4,4,p);
                c.drawLine(50,63,50,70,p); c.drawLine(39,70,61,70,p);
                p.setStyle(Paint.Style.FILL); p.setColor(0x7a07142b);c.drawCircle(82,82,6.5f,p);
                p.setColor(online?0xff69f1af:0xffa9b4c5); c.drawCircle(82,82,4.6f,p);
            } else if(kind==PAD) {
                c.drawPath(pad,p);c.drawLine(32,47,42,47,p);c.drawLine(37,42,37,52,p);
                p.setStyle(Paint.Style.FILL); c.drawCircle(61,49,2.5f,p);c.drawCircle(66,44,2.5f,p);
            } else if(kind==LINK) {
                c.save(); c.rotate(-42,50,50);
                c.drawArc(22,39,45,61,90,180,false,p);
                c.drawLine(33,39,44,39,p);c.drawLine(33,61,44,61,p);
                c.drawArc(55,39,78,61,-90,180,false,p);
                c.drawLine(56,39,67,39,p);c.drawLine(56,61,67,61,p);c.drawLine(40,50,60,50,p);
                c.restore();
            } else if(kind==GRAPHICS) {
                for(int y=34;y<70;y+=16) {
                    int x=y==50?61:40;
                    c.drawLine(29,y,x-6,y,p); c.drawLine(x+6,y,71,y,p); c.drawCircle(x,y,5,p);
                }
            } else {
                c.drawArc(31,31,69,69,-35,291,false,p);
                c.drawLine(58,37,68,37,p);c.drawLine(68,27,68,37,p);
            }
            if(isSelected()) {
                p.setStyle(Paint.Style.STROKE);
                if(isFocused()) {
                    p.setColor((accent&0xffffff)|0x66000000);
                    p.setStrokeWidth(5.2f);
                    c.drawRoundRect(2.6f,2.6f,97.4f,97.4f,17.4f,17.4f,p);
                }
                p.setColor(isFocused()?WHITE:0xb0dceaff);
                float pulse=0;
                if(isFocused() && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                    pulse=(float)Math.sin(android.os.SystemClock.uptimeMillis()*.003);
                    postInvalidateDelayed(40);
                }
                p.setStrokeWidth(isFocused()?2f+.38f*pulse:1.35f);
                c.drawRoundRect(1.6f,1.6f,98.4f,98.4f,18.4f,18.4f,p);
            }
            c.restore();
        }
    }
}
