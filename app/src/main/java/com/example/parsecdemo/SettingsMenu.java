package com.example.parsecdemo;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.*;

import com.google.android.material.slider.Slider;

import static com.example.parsecdemo.ConsoleUi.*;

/** Two independent focus columns. Moving between them never changes a setting. */
final class SettingsMenu extends FrameLayout {
    private final Activity activity;
    private final SelectionColumn tabs;
    private final ScrollView right;
    private final TextView heading,help;
    private final LinearLayout[] pages;
    private final View[] lastFocus;
    private final int[] scroll;
    private int selected=-1;
    private static final PathInterpolator EASE=new PathInterpolator(.18f,.8f,.2f,1);

    SettingsMenu(Activity a,String[] names,int[] icons,LinearLayout[] sections,int initial,
                 SettingsPanel.OnCloseListener close) {
        super(a);
        activity=a;
        pages=sections;
        lastFocus=new View[pages.length];
        scroll=new int[pages.length];
        boolean compact=a.getResources().getConfiguration().screenWidthDp<760;
        setClickable(true);
        if(a instanceof ParsecActivity)MenuFeedback.bind(this);
        boolean streaming=a instanceof ParsecActivity;
        setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                streaming?new int[]{0xff090f1b,0xff111e30,0xff0b1320}
                        :new int[]{0x85050913,0xc808101e,0xb5070e1c}));
        LinearLayout content=new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        int side=dp(a,compact?16:59);
        content.setPadding(side,dp(a,compact?5:12),side,dp(a,compact?10:23));
        addView(content,F,F);

        LinearLayout top=new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=text(a,"Settings",compact?23:30,WHITE);
        title.setTypeface(Typeface.create("sans-serif-light",0));
        top.addView(title,W,F);
        TextView arrow=text(a,"›",compact?22:29,0x99dce7f9);
        arrow.setGravity(Gravity.CENTER);
        top.addView(arrow,dp(a,compact?26:43),F);
        heading=text(a,"",compact?19:26,0xffdfebfa);
        heading.setSingleLine();heading.setEllipsize(TextUtils.TruncateAt.END);
        heading.setTypeface(Typeface.create("sans-serif-light",0));
        heading.setAccessibilityHeading(true);
        top.addView(heading,new LinearLayout.LayoutParams(0,F,1));
        int screen=a.getResources().getConfiguration().screenWidthDp;
        if(!compact) {
            if(screen>=1100)
                top.addView(controlHint(a,"Category",KbmButtonIcon.L1,KbmButtonIcon.R1));
            if(screen>=930){
                top.addView(controlHint(a,"Select",KbmButtonIcon.CROSS));
                top.addView(controlHint(a,"Back",KbmButtonIcon.CIRCLE));
            }
        }
        if(screen>=615)top.addView(new ConsoleStatus(a),W,W);
        View exit=icon(a,R.drawable.ic_close,13,"Close",close::onClose);
        top.addView(exit,dp(a,48),dp(a,48));
        content.addView(top,F,dp(a,compact?56:80));

        LinearLayout split=new LinearLayout(a);
        split.setPadding(0,dp(a,compact?3:14),0,0);
        content.addView(split,new LinearLayout.LayoutParams(F,0,1));
        ScrollView left=scroller(a);
        left.setVerticalScrollBarEnabled(false);
        tabs=new SelectionColumn(a,true);
        left.addView(tabs,F,W);
        LinearLayout sidebar=new LinearLayout(a);
        sidebar.setOrientation(LinearLayout.VERTICAL);
        sidebar.addView(left,new LinearLayout.LayoutParams(F,0,1));
        help=text(a,"",14,SOFT);
        help.setLineSpacing(dp(a,2),1);
        help.setMaxLines(4);help.setEllipsize(TextUtils.TruncateAt.END);
        help.setPadding(dp(a,16),dp(a,9),dp(a,6),0);
        int height=getResources().getConfiguration().screenHeightDp;
        if(!compact && height>=565)sidebar.addView(help,F,dp(a,96));
        else if(height>=395 && screen>=560){
            help.setPadding(dp(a,8),dp(a,5),dp(a,6),0);
            help.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,13);
            help.setMaxLines(2);
            content.addView(help,F,dp(a,41));
        }
        split.addView(sidebar,dp(a,compact?136:234),F);
        View divider=new View(a);
        divider.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x19ffffff,0x24ffffff,0x00ffffff}));
        LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(1,F);
        line.leftMargin=line.rightMargin=dp(a,compact?8:26);
        split.addView(divider,line);
        right=scroller(a);
        right.setScrollBarSize(dp(a,2));
        right.setScrollbarFadingEnabled(true);
        right.setVerticalFadingEdgeEnabled(true);
        right.setFadingEdgeLength(dp(a,12));
        split.addView(right,new LinearLayout.LayoutParams(0,F,1));

        for(int i=0;i<pages.length;i++){
            final int index=i;
            TextView tab=text(a,names[i],compact?14:17,SOFT);
            tab.setGravity(Gravity.CENTER_VERTICAL);
            tab.setPadding(dp(a,compact?9:17),0,dp(a,7),0);
            if(!compact)leading(tab,icons[i],22,WHITE,14);
            tab.setDefaultFocusHighlightEnabled(false);
            tab.setFocusable(true);
            tab.setSoundEffectsEnabled(false);
            tab.setOnClickListener(v->{
                MenuFeedback.play(a,MenuFeedback.Cue.PAGE);
                if(index==selected)enterPage();
                else {
                    // Keep D-pad input in the new category even after switching by touch.
                    tab.requestFocusFromTouch();
                    if(selected!=index)select(index);
                }
            });
            tab.setOnFocusChangeListener((v,focused)->{if(focused)select(index);});
            tabs.addView(tab,F,dp(a,compact?50:58));
        }
        select(initial);
        View first=tabs.getChildAt(initial);
        first.post(()->{if(isShown() && !right.hasFocus() && selected==initial)first.requestFocusFromTouch();});
        intro(top);
        enter(split,1);
        if(android.os.Build.VERSION.SDK_INT>=33)SettingsPanel.registerBack(this,close);
    }
    private static ScrollView scroller(Activity a) {
        ScrollView v=new ScrollView(a) {
            private boolean movingFocus;
            @Override public void requestChildFocus(View child,View focused){
                movingFocus=isLaidOut() && !isLayoutRequested() && ValueAnimator.areAnimatorsEnabled();
                super.requestChildFocus(child,focused);
                if(!movingFocus)return;
                movingFocus=false;
                Rect bounds=new Rect();
                focused.getDrawingRect(bounds);
                offsetDescendantRectToMyCoords(focused,bounds);
                int delta=computeScrollDeltaToGetChildRectOnScreen(bounds);
                if(delta!=0)smoothScrollBy(0,delta);
            }
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) {
                if(movingFocus)return 0;
                // Keep explanatory text immediately below the selected setting in view.
                int margin=Math.min(getHeight()/6,dp(a,54));
                if(getChildCount()==0 || r.height()+margin>=getHeight())
                    return super.computeScrollDeltaToGetChildRectOnScreen(r);
                Rect padded=new Rect(r);
                padded.bottom=Math.min(getChildAt(0).getHeight(),r.bottom+margin);
                padded.top=Math.max(0,r.top-margin);
                return super.computeScrollDeltaToGetChildRectOnScreen(padded);
            }
        };
        v.setOverScrollMode(OVER_SCROLL_NEVER);
        v.setFocusable(false);
        v.setClipToPadding(false);
        return v;
    }
    private void select(int index) {
        if(selected==index)return;
        int direction=Integer.compare(index,selected);
        if(selected>=0)scroll[selected]=right.getScrollY();
        selected=index;
        TextView tab=(TextView)tabs.getChildAt(index);
        for(int i=0;i<pages.length;i++) {
            TextView item=(TextView)tabs.getChildAt(i);
            item.setSelected(i==index);
            item.setTextColor(i==index?WHITE:SOFT);
            item.animate().alpha(i==index?1:.84f).setDuration(155).start();
        }
        tabs.follow(tab);
        heading.setText(tab.getText());
        right.removeAllViews();
        LinearLayout page=pages[index];
        right.addView(page,F,W);
        // Wait for the new scroll range before restoring a long page.
        right.scrollTo(0,0);
        if(scroll[index]!=0)androidx.core.view.OneShotPreDrawListener.add(right,()->{
            if(selected==index && !right.hasFocus())right.scrollTo(0,scroll[index]);
        });
        for(View view:new View[]{heading,page}) {
            view.animate().cancel();
            boolean animate=ValueAnimator.areAnimatorsEnabled();
            view.setTranslationY(animate?direction*dp(activity,view==page?22:10):0);
            view.setAlpha(animate?0:1);
            if(animate)view.animate().translationY(0).alpha(1).setDuration(view==page?280:210)
                    .setInterpolator(EASE).start();
        }
    }
    @Override public void requestChildFocus(View child,View focused) {
        super.requestChildFocus(child,focused);
        if(selected<0)return;
        if(right.hasFocus())lastFocus[selected]=focused;
        if(help.getParent()!=null){
            String hint=right.hasFocus()?description(pages[selected].getFocusedChild()):"";
            if(!hint.contentEquals(help.getText())){
                help.setText(hint);
                if(!hint.isEmpty())appear(help);
            }
        }
        // Android may move focus across both branches without redrawing the old one.
        tabs.invalidate();
        pages[selected].invalidate();
    }
    private String description(View row){
        if(row==null)return "";
        if(row==((SelectionColumn)pages[selected]).individualFocus)
            return "Move left or right to preview a color. Press Cross to keep it.";
        if(!(row instanceof ViewGroup group) || !(group.getChildAt(0) instanceof TextView title))
            return selected==0?"Pair your PC to use adaptive triggers in supported games.":"";
        return switch(title.getText().toString()){
            case "Built-in controller" -> "Send the Portal’s physical buttons and sticks to the host.";
            case "Test controller" -> "Check your inputs locally before connecting to a PC.";
            case "Touch gamepad" -> "Show gamepad controls over the video.";
            case "Mouse Movement" -> "Use the screen as a touchpad or tap directly where you want the pointer.";
            case "Right Click Position" -> "Choose where a two-finger tap clicks.";
            case "Cursor Scale" -> "Adjust the size of the pointer on this screen.";
            case "Mouse Sensitivity" -> "Adjust how far the pointer moves with each swipe.";
            case "Scroll Sensitivity" -> "Adjust how quickly two fingers scroll a page.";
            case "Host Resolution" -> "Choose the display size to request when you connect.";
            case "Host Refresh Rate" -> "Choose the refresh rate to request from your PC.";
            case "Low Latency Video" -> "Reduce the time frames spend waiting to be displayed.";
            case "Experimental Renderer" -> "Try the alternative video renderer on your next stream.";
            case "EGL Presentation Timing" -> "Let the renderer adjust when each frame reaches the display.";
            case "Force Software Decoder" -> "Use the CPU for decoding if hardware playback has problems.";
            case "Show Performance Stats" -> "Monitor frame rate and latency during a stream.";
            case "Detailed Performance Stats" -> "Show additional graphs when performance stats are on.";
            case "Background motion" -> "Animate the background and the highlights around selected tiles.";
            case "Game artwork as background" -> "Fill the Games screen with artwork from the shared library.";
            case "Particles over artwork" -> "Add drifting lights when game artwork and background motion are on.";
            case "Fade idle controls" -> "Dim hints and stream details after eight seconds of inactivity.";
            case "Navigation sounds" -> "Play short sounds when moving through menus.";
            case "Menu volume" -> "Adjust menu sounds independently of stream audio.";
            case "Dialog and overlay theme" -> "Choose the appearance of Android dialogs and overlays.";
            case "Orientation" -> "Choose how the display rotates during a stream.";
            case "Audio delay" -> "Move sound later if it plays ahead of video.";
            case "Low Latency Wi-Fi" -> "Request a faster response from Wi-Fi while streaming.";
            case "Never Show Overlay" -> "Keep the floating stream controls hidden.";
            case "Hide Status Bar" -> "Hide Android’s status bar during the stream.";
            case "Show Keyboard Button" -> "Keep a keyboard shortcut on the stream screen.";
            default -> "";
        };
    }
    private void enterPage() {
        View target=lastFocus[selected];
        if(target!=null && target.isShown() && target.requestFocusFromTouch())return;
        java.util.List<View> targets=pages[selected].getFocusables(FOCUS_FORWARD);
        for(View v:targets)if(v.isSelected() && v.requestFocusFromTouch())return;
        for(View v:targets)if(v.requestFocusFromTouch())return;
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int key=event.getKeyCode();
        if(key==KeyEvent.KEYCODE_BUTTON_L1 || key==KeyEvent.KEYCODE_BUTTON_R1) {
            if(event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0){
                int next=selected+(key==KeyEvent.KEYCODE_BUTTON_L1?-1:1);
                if(next>=0 && next<pages.length)tabs.getChildAt(next).requestFocusFromTouch();
            }
            return true;
        }
        if(event.getAction()==KeyEvent.ACTION_DOWN){
            if(tabs.hasFocus() && key==KeyEvent.KEYCODE_DPAD_RIGHT){enterPage();return true;}
            if(right.hasFocus() && (key==KeyEvent.KEYCODE_DPAD_LEFT || key==KeyEvent.KEYCODE_DPAD_RIGHT)){
                View f=findFocus();
                if(f instanceof Slider bar){
                    float delta=bar.getStepSize()*(key==KeyEvent.KEYCODE_DPAD_LEFT?-1:1);
                    float next=Math.max(bar.getValueFrom(),Math.min(bar.getValueTo(),bar.getValue()+delta));
                    bar.setValue(Math.round(next*100)/100f);
                    return true;
                }
                if(f!=null && f.getParent() instanceof LinearLayout row && row.getOrientation()==LinearLayout.HORIZONTAL) {
                    int n=row.indexOfChild(f)+(key==KeyEvent.KEYCODE_DPAD_LEFT?-1:1);
                    View adjacent=row.getChildAt(n);
                    if(adjacent!=null && adjacent.isFocusable() && adjacent.requestFocusFromTouch())return true;
                }
                if(key==KeyEvent.KEYCODE_DPAD_LEFT)tabs.getChildAt(selected).requestFocusFromTouch();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    /** Draw one continuous outline around the focused item, including nested sliders. */
    static final class SelectionColumn extends LinearLayout {
        private final boolean categories;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private ValueAnimator move;
        View individualFocus;
        private View current;
        private float top,bottom;
        private int accent;
        SelectionColumn(Activity a,boolean categories) {
            super(a);
            this.categories=categories;
            setOrientation(VERTICAL);
            setWillNotDraw(false);
        }
        void follow(View next) {
            accent=new Settings(getContext()).palette().light;
            if(next==current)return;
            if(move!=null)move.cancel();
            boolean animate=current!=null && isLaidOut() && ValueAnimator.areAnimatorsEnabled();
            current=next;
            if(!animate) {
                top=next.getTop();bottom=next.getBottom();invalidate();return;
            }
            float y=top,z=bottom;
            move=ValueAnimator.ofFloat(0,1);
            move.setDuration(195);move.setInterpolator(EASE);
            move.addUpdateListener(v->{
                float t=(float)v.getAnimatedValue();
                top=y+(next.getTop()-y)*t;bottom=z+(next.getBottom()-z)*t;
                invalidate();
            });
            move.start();
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b) {
            super.onLayout(changed,l,t,r,b);
            if(current!=null && (move==null || !move.isRunning())){
                top=current.getTop();bottom=current.getBottom();
            }
        }
        @Override public void requestChildFocus(View child,View focused) {
            super.requestChildFocus(child,focused);follow(child);invalidate();
        }
        @Override public void clearChildFocus(View child) {
            super.clearChildFocus(child);invalidate();
        }
        @Override protected void dispatchDraw(Canvas c) {
            super.dispatchDraw(c);
            if(current==null || (!categories && !hasFocus()))return;
            if(current==individualFocus)return;
            float gap=dp(getContext(),2),radius=dp(getContext(),8);
            float edge=getWidth()-gap;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(hasFocus()?0x17ecf4ff:0x15e2ecff);
            c.drawRoundRect(gap,top+gap,edge,bottom-gap,radius,radius,paint);
            if(hasFocus()) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(getContext(),6));
                paint.setColor((accent&0xffffff)|0x38000000);
                c.drawRoundRect(gap,top+gap,edge,bottom-gap,radius,radius,paint);
                paint.setStrokeWidth(dp(getContext(),1.6f));
                paint.setColor(0xe8f5faff);
                c.drawRoundRect(gap,top+gap,edge,bottom-gap,radius,radius,paint);
            }
        }
    }
}
