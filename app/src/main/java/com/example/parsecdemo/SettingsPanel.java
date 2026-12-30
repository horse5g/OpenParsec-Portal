package com.example.parsecdemo;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import static com.example.parsecdemo.ConsoleUi.*;
import com.google.android.material.slider.Slider;

/** A single settings panel shared by the home screen and stream. */
public final class SettingsPanel {
    public interface OnCloseListener { void onClose(); }
    public static FrameLayout build(Activity a, Settings s, OnCloseListener close) {
        return build(a,s,close,0);
    }
    static FrameLayout build(Activity a, Settings s, OnCloseListener onClose,int initial) {
        boolean small=a.getResources().getConfiguration().screenWidthDp<760;
        SettingsMenu.SelectionColumn controller=new SettingsMenu.SelectionColumn(a,false);
        controller.addView(companion(a,s,small),F,dp(a,small?126:156));
        group(a,controller,"Input");
        controller.addView(rowToggle(a,"Built-in controller",s.physicalController(),s::physicalController));
        addDivider(a,controller);
        controller.addView(rowAction(a,"Test controller","Check buttons, sticks and triggers on this device.",
                () -> a.startActivity(new android.content.Intent(a,ControllerCheckActivity.class))));

        if(a instanceof ParsecActivity session) {
            addDivider(a,controller);
            View touch=rowToggle(a,"Touch gamepad",session.touchPadVisible(),session::showTouchPad);
            if(!session.canUseTouchPad()) {
                touch.setEnabled(false);
                touch.setAlpha(.5f);
                ((ViewGroup)touch).getChildAt(1).setEnabled(false);
                controller.addView(rowNote(a,"Touch controls need a connected standard gamepad. Turn off passthrough and KBM first."));
            }
            controller.addView(touch);
        }

        // Interactivity
        SettingsMenu.SelectionColumn interact=new SettingsMenu.SelectionColumn(a,false);
        group(a,interact,"Touch input");
        interact.addView(rowPicker(a, "Mouse Movement",
                new String[]{"Touchpad", "Direct"},
                new String[]{Settings.CURSOR_TOUCHPAD, Settings.CURSOR_DIRECT},
                s.cursorMode(), s::cursorMode));
        addDivider(a, interact);
        interact.addView(rowPicker(a, "Right Click Position",
                new String[]{"First Finger", "Middle", "Second Finger"},
                new String[]{Settings.RIGHTCLICK_FIRST, Settings.RIGHTCLICK_MIDDLE, Settings.RIGHTCLICK_SECOND},
                s.rightClickPosition(), s::rightClickPosition));
        group(a,interact,"Pointer and scrolling");
        interact.addView(rowSlider(a, "Cursor Scale", s.cursorScale(), 0.1f, 4f, 0.1f, s::cursorScale));
        addDivider(a, interact);
        interact.addView(rowSlider(a, "Mouse Sensitivity", s.mouseSensitivity(), 0.1f, 4f, 0.1f, s::mouseSensitivity));
        addDivider(a, interact);
        interact.addView(rowSlider(a, "Scroll Sensitivity", s.scrollSensitivity(), 1f, 10f, 1f, s::scrollSensitivity));

        // Graphics
        SettingsMenu.SelectionColumn graphics=new SettingsMenu.SelectionColumn(a,false);
        group(a,graphics,"Host display");
        graphics.addView(rowPickerInt(a, "Host Resolution",
                Settings.RESOLUTION_LABELS,
                new int[]{0, 1, 2, 3, 4},
                s.resolutionIndex(), s::resolutionIndex));
        addDivider(a, graphics);
        graphics.addView(rowPickerInt(a, "Host Refresh Rate",
                new String[]{"Auto", "120 Hz", "60 Hz", "30 Hz"},
                new int[]{0, 120, 60, 30},
                s.preferredFps(), s::preferredFps));
        // Honest note: resolution/refresh only apply when you're the owner of
        // the host PC connecting first (i.e. streaming your own machine).
        graphics.addView(rowNote(a,
                "Resolution and refresh rate apply when you’re the first to connect to your own PC."));
        group(a,graphics,"Video rendering");
        graphics.addView(rowToggle(a, "Low Latency Video",
                s.lowLatency(), s::lowLatency));
        addDivider(a, graphics);
        graphics.addView(rowToggle(a, "Experimental Renderer",
                s.experimentalRenderer(), s::experimentalRenderer));
        addDivider(a,graphics);
        graphics.addView(rowToggle(a, "EGL Presentation Timing",
                s.presentationTiming(), s::presentationTiming));
        graphics.addView(rowNote(a,"EGL timing requires Experimental Renderer and Low Latency Video. Changes take effect next session."));
        addDivider(a, graphics);
        graphics.addView(rowToggle(a, "Force Software Decoder",
                s.decoderCompatibility(), s::decoderCompatibility));
        group(a,graphics,"Performance");
        graphics.addView(rowToggle(a, "Show Performance Stats",
                s.showStats(), s::showStats));
        addDivider(a, graphics);
        graphics.addView(rowToggle(a, "Detailed Performance Stats",
                s.detailedStats(), s::detailedStats));
        graphics.addView(rowNote(a,"Adds timing graphs and audio diagnostics when stats are visible."));

        // Appearance
        SettingsMenu.SelectionColumn appearance=new SettingsMenu.SelectionColumn(a,false);
        FlowBackdrop preview=new FlowBackdrop(a);
        FrameLayout sample=new FrameLayout(a);
        sample.setBackground(shape(a,0xff060a14,14,0));
        sample.setClipToOutline(true);
        sample.addView(preview,F,F);
        LinearLayout caption=catCard(a);
        caption.setPadding(dp(a,18),0,0,0);
        caption.setGravity(Gravity.CENTER_VERTICAL);
        TextView themeTitle=text(a,"Theme color",13,SOFT);
        caption.addView(themeTitle);
        TextView colorName=text(a,s.palette().label,26,WHITE);
        colorName.setTypeface(Typeface.create("sans-serif-light",0));
        caption.addView(colorName);
        sample.addView(caption,F,F);
        appearance.addView(sample,F,dp(a,small?82:104));
        LinearLayout swatches=new LinearLayout(a);
        swatches.setGravity(Gravity.CENTER_VERTICAL);
        for(MenuTheme theme:MenuTheme.values()){
            View swatch=new ColorSwatch(a,theme);
            swatch.setSelected(s.palette()==theme);
            swatch.setOnFocusChangeListener((v,focused)->{
                scale(v,focused?1.10f:1f);
                MenuTheme value=focused?theme:s.palette();
                themeTitle.setText(value==s.palette()?"Theme color":"Preview");
                colorName.setText(value.label);
                preview.preview(value);
            });
            swatch.setSoundEffectsEnabled(false);
            swatch.setOnClickListener(v->{
                MenuFeedback.play(a,MenuFeedback.Cue.SELECT);
                for(int i=0;i<swatches.getChildCount();i++){
                    View item=swatches.getChildAt(i);
                    item.setSelected(item==v);
                }
                themeTitle.setText("Theme color");
                colorName.setText(theme.label);
                s.palette(theme);
                preview.refresh();
                if(a instanceof HostListActivity home)home.refreshTheme();
            });
            swatches.addView(swatch,new LinearLayout.LayoutParams(0,dp(a,56),1));
        }
        appearance.addView(swatches,F,dp(a,small?66:83));
        appearance.individualFocus=swatches;
        addDivider(a,appearance);
        appearance.addView(rowToggle(a,"Background motion",s.menuMotion(),enabled->{
            s.menuMotion(enabled);
            preview.refresh();
            if(a instanceof HostListActivity home)home.refreshTheme();
        }));
        addDivider(a,appearance);
        appearance.addView(rowToggle(a,"Game artwork as background",s.gameArtwork(),s::gameArtwork));
        addDivider(a,appearance);
        appearance.addView(rowToggle(a,"Particles over artwork",s.artParticles(),s::artParticles));
        addDivider(a,appearance);
        appearance.addView(rowToggle(a,"Fade idle controls",s.idleFade(),s::idleFade));
        group(a,appearance,"Menu sounds");
        appearance.addView(rowToggle(a,"Navigation sounds",s.menuSounds(),enabled->{
            s.menuSounds(enabled);
            if(enabled)MenuFeedback.play(a,MenuFeedback.Cue.SELECT);
        }));
        addDivider(a,appearance);
        appearance.addView(rowSlider(a,"Menu volume",s.menuVolume(),0,100,1,value->{
            s.menuVolume(Math.round(value));
            MenuFeedback.play(a,MenuFeedback.Cue.MOVE);
        }));
        group(a,appearance,"Window");
        appearance.addView(rowPicker(a, "Dialog and overlay theme",
                new String[]{"System default", "Light", "Dark"},
                new String[]{Settings.THEME_SYSTEM, Settings.THEME_LIGHT, Settings.THEME_DARK},
                s.themeMode(), v -> {
                    s.themeMode(v);
                    androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
                            ParsecApp.nightModeFor(v));
                }));
        addDivider(a, appearance);
        appearance.addView(rowPicker(a, "Orientation",
                new String[]{"Auto", "Landscape", "Portrait"},
                new String[]{Settings.ORIENT_AUTO, Settings.ORIENT_LANDSCAPE, Settings.ORIENT_PORTRAIT},
                s.orientation(), s::orientation));

        // Misc
        SettingsMenu.SelectionColumn misc=new SettingsMenu.SelectionColumn(a,false);
        if (a instanceof ParsecActivity session) {
            group(a,misc,"Audio");
            LinearLayout delay=row(a,"Audio delay");
            delay.setPadding(dp(a,16),0,dp(a,16),0);
            Slider bar=new Slider(a);
            bar.setValueFrom(0);
            bar.setValueTo(1000);
            bar.setStepSize(25);
            bar.setValue(session.audioDelayMs());
            bar.setContentDescription("Audio delay in milliseconds");
            bar.setLabelFormatter(value->value==0?"Off":Math.round(value)+" ms");
            styleSlider(a,bar);
            TextView amount=text(a,session.audioDelayMs()==0?"Off":session.audioDelayMs()+" ms",15,BLUE);
            amount.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            bar.addOnChangeListener((slider,value,fromUser)->{
                int ms=Math.round(value);
                session.setAudioDelayMs(ms);
                amount.setText(ms==0?"Off":ms+" ms");
            });
            delay.addView(bar,dp(a,small?105:245),dp(a,50));
            delay.addView(amount,dp(a,72),W);
            misc.addView(delay);
            misc.addView(rowNote(a,"For sound ahead of video. Applies to this session only. Leave off for games."));
        }
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            group(a,misc,"Connection");
            misc.addView(rowToggle(a, "Low Latency Wi-Fi", s.wifiLatency(), s::wifiLatency));
            misc.addView(rowNote(a, "Only while streaming. May use more battery."));
        }
        group(a,misc,"Overlay");
        misc.addView(rowToggle(a, "Never Show Overlay", s.noOverlay(), s::noOverlay));
        addDivider(a, misc);
        misc.addView(rowToggle(a, "Hide Status Bar", s.hideStatusBar(), s::hideStatusBar));
        addDivider(a, misc);
        misc.addView(rowToggle(a, "Show Keyboard Button", s.showKeyboardButton(), s::showKeyboardButton));

        SettingsMenu.SelectionColumn about=new SettingsMenu.SelectionColumn(a,false);
        LinearLayout identity=new LinearLayout(a);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageView logo=new android.widget.ImageView(a);
        logo.setImageResource(R.drawable.parsec_logo);
        identity.addView(logo,dp(a,75),dp(a,75));
        identity.addView(rowAction(a,"OpenParsec Portal","Version "+BuildConfig.VERSION_NAME,null));
        about.addView(identity,F,dp(a,109));
        group(a,about,"Credits");
        about.addView(rowAction(a,"Android port","NomadsGalaxy",null));
        addDivider(a,about);
        about.addView(rowAction(a,"Original OpenParsec","hugeBlack",null));
        String[] names={"Controller","Mouse and touch","Graphics","Appearance","Stream controls","About"};
        int[] icons={R.drawable.ic_console_pad,R.drawable.ic_console_pointer,R.drawable.ic_console_display,
                R.drawable.ic_console_theme,R.drawable.ic_console_sliders,R.drawable.ic_console_info};
        LinearLayout[] sections={controller,interact,graphics,appearance,misc,about};
        return new SettingsMenu(a,names,icons,sections,initial,onClose);
    }

    @androidx.annotation.RequiresApi(33)
    static void registerBack(View panel,OnCloseListener close) {
        panel.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            final android.window.OnBackInvokedCallback back=close::onClose;
            android.window.OnBackInvokedDispatcher dispatcher;
            public void onViewAttachedToWindow(View v) {
                dispatcher=v.findOnBackInvokedDispatcher();
                if(dispatcher!=null) dispatcher.registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY,back);
            }
            public void onViewDetachedFromWindow(View v) {
                if(dispatcher!=null) dispatcher.unregisterOnBackInvokedCallback(back);
            }
        });
    }
    private static final class ColorSwatch extends View {
        final MenuTheme theme;
        final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        android.graphics.Shader tint;
        float progress;
        android.animation.ValueAnimator trace;
        @Override public void setSelected(boolean checked){
            if(checked==isSelected())return;
            super.setSelected(checked);
            if(trace!=null)trace.cancel();
            if(!checked || !isLaidOut() || !android.animation.ValueAnimator.areAnimatorsEnabled()){
                progress=checked?1:0;
                invalidate();
                return;
            }
            trace=android.animation.ValueAnimator.ofFloat(0,1);
            trace.setDuration(210);
            trace.addUpdateListener(v->{progress=(float)v.getAnimatedValue();invalidate();});
            trace.start();
        }
        ColorSwatch(Context a,MenuTheme theme){
            super(a);this.theme=theme;
            setContentDescription(theme.label);
            interactive(this);
        }
        @Override protected void onSizeChanged(int w,int h,int ow,int oh) {
            tint=new android.graphics.LinearGradient(w*.4f,h*.18f,w*.6f,h*.78f,
                theme.light,theme.deep,android.graphics.Shader.TileMode.CLAMP);
        }
        @Override protected void drawableStateChanged(){super.drawableStateChanged();invalidate();}
        @Override protected void onDraw(android.graphics.Canvas c){
            float x=getWidth()/2f,y=getHeight()/2f;
            float r=Math.min(Math.min(x,y)*.60f,dp(getContext(),17));
            paint.setAlpha(255);paint.setShader(tint);paint.setStyle(android.graphics.Paint.Style.FILL);
            c.drawCircle(x,y,r,paint);paint.setShader(null);
            if(isSelected() || isFocused()){
                paint.setColor(isFocused()?WHITE:0xb0ffffff);
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(dp(getContext(),isFocused()?2.5f:1.3f));
                c.drawCircle(x,y,r+dp(getContext(),4),paint);
                if(isSelected()){
                    paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                    paint.setStrokeWidth(dp(getContext(),2));
                    paint.setColor(0xff102038);
                    float a=Math.min(1,progress/.35f),b=(progress-.35f)/.65f;
                    c.drawLine(x-r*.42f,y,x-r*(.42f-.31f*a),y+r*.31f*a,paint);
                    if(b>0)c.drawLine(x-r*.11f,y+r*.31f,x+r*(.54f*b-.11f),y+r*(.31f-.61f*b),paint);
                }
            }
        }
    }
    private static LinearLayout catCard(Context a) {
        LinearLayout l=new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private static void group(Activity a,LinearLayout parent,String label) {
        TextView t=text(a,label,15,SOFT);
        t.setAccessibilityHeading(true);
        t.setTypeface(Typeface.create("sans-serif-medium",0));
        t.setPadding(dp(a,16),dp(a,parent.getChildCount()==0?6:21),0,dp(a,9));
        parent.addView(t,F,W);
        addDivider(a,parent);
    }
    private static View companion(Activity a,Settings settings,boolean small) {
        FrameLayout banner=new FrameLayout(a);
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        bg.setOrientation(android.graphics.drawable.GradientDrawable.Orientation.TL_BR);
        bg.setCornerRadius(dp(a,10));
        banner.setBackground(bg);
        banner.setClipToOutline(true);
        int artWidth=dp(a,small?120:210);
        android.widget.ImageView art=new android.widget.ImageView(a);
        art.setImageResource(R.drawable.dualsense_front);
        art.setImageTintList(ColorStateList.valueOf(0xe5edf7ff));
        FrameLayout.LayoutParams image=new FrameLayout.LayoutParams(artWidth,F,Gravity.END|Gravity.CENTER_VERTICAL);
        image.rightMargin=dp(a,small?6:24);
        banner.addView(art,image);
        LinearLayout copy=catCard(a);
        copy.setGravity(Gravity.CENTER_VERTICAL);
        copy.setPadding(dp(a,small?13:24),0,dp(a,10),0);
        TextView title=text(a,"DualSense passthrough",small?16:22,WHITE);
        title.setTypeface(Typeface.create("sans-serif-light",0));
        copy.addView(title);
        TextView body=text(a,"",14,SOFT);
        if(!small) {
            body.setPadding(0,dp(a,5),0,0);
            copy.addView(body);
        }
        TextView link=text(a,"",14,WHITE);
        // Pairing can change in the separate Companion screen. Refresh on return.
        Runnable refresh=()->{
            boolean paired=DualSenseLink.enabled(a);
            link.setText(paired?"Manage PC":"Pair PC");
            body.setText(paired?"Manage your paired PC and adaptive triggers.":"Pair your PC for adaptive triggers in supported games.");
            bg.setColors(new int[]{0xff17293d,0xff0f1d34,
                    androidx.core.graphics.ColorUtils.blendARGB(0xff0a1429,settings.palette().deep,.56f)});
        };
        refresh.run();
        banner.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            private final android.view.ViewTreeObserver.OnWindowFocusChangeListener listener=
                    focused->{if(focused)refresh.run();};
            public void onViewAttachedToWindow(View view){
                refresh.run();
                view.getViewTreeObserver().addOnWindowFocusChangeListener(listener);
            }
            public void onViewDetachedFromWindow(View view){
                view.getViewTreeObserver().removeOnWindowFocusChangeListener(listener);
            }
        });
        link.setGravity(Gravity.CENTER);
        link.setTypeface(Typeface.create("sans-serif-medium",0));
        link.setBackground(shape(a,0x31ffffff,25,0));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(a,115),dp(a,34));
        lp.topMargin=dp(a,small?9:15);copy.addView(link,lp);
        FrameLayout.LayoutParams words=new FrameLayout.LayoutParams(F,F);
        if(a.getResources().getConfiguration().screenWidthDp>=550)words.rightMargin=artWidth+image.rightMargin;
        else art.setVisibility(View.GONE);
        banner.addView(copy,words);
        banner.setDefaultFocusHighlightEnabled(false);
        banner.setFocusable(true);
        MenuFeedback.click(banner,()->a.startActivity(new Intent(a,DualSenseActivity.class),fadeOptions(a)));
        banner.setOnFocusChangeListener((v,f)->{
            art.animate().scaleX(f?1.04f:1).scaleY(f?1.04f:1).setDuration(225).start();
            link.setBackground(shape(a,f?WHITE:0x31ffffff,25,0));
            link.setTextColor(f?INK:WHITE);
        });
        return banner;
    }

    private static void addDivider(Context a, LinearLayout parent) {
        View v = new View(a);
        v.setBackgroundColor(0x1eccdeff);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = dp(a, 16);
        lp.rightMargin = dp(a, 16);
        parent.addView(v, lp);
    }

    /** A small explanatory caption row (no control), used for honest notes
     *  like "this setting only applies when streaming your own PC". */
    private static View rowNote(Context a, String text) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextColor(SOFT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        int p = dp(a, 14);
        t.setPadding(p + dp(a, 2), dp(a, 6), p + dp(a, 2), dp(a, 10));
        return t;
    }

    private static LinearLayout row(Context a, String label) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setDefaultFocusHighlightEnabled(false);
        row.setBackground(pressFeedback(a));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(a,58));
        int p = dp(a, 14);
        row.setPadding(p + dp(a, 2), p, p + dp(a, 2), p);

        TextView t = new TextView(a);
        t.setText(label);
        t.setTextColor(WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(t, lp);
        return row;
    }

    public interface StringSetter { void set(String v); }
    public interface IntSetter { void set(int v); }
    public interface FloatSetter { void set(float v); }
    public interface BoolSetter { void set(boolean v); }

    private static View rowPicker(Context a,String label,String[] labels,String[] values,
                                  String current,StringSetter setter) {
        int choice=0;
        for(int i=0;i<values.length;i++) if(values[i].equals(current)) choice=i;
        return picker(a,label,labels,choice,i->setter.set(values[i]));
    }

    private static View rowPickerInt(Context a,String label,String[] labels,int[] values,
                                     int current,IntSetter setter) {
        int choice=0;
        for(int i=0;i<values.length;i++) if(values[i]==current) choice=i;
        return picker(a,label,labels,choice,i->setter.set(values[i]));
    }

    private static void chevron(TextView label) {
        label.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.ic_console_next,0);
        label.setCompoundDrawablePadding(dp(label.getContext(),10));
    }

    private static android.graphics.drawable.Drawable pressFeedback(Context a) {
        return new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x26ffffff),null,shape(a,WHITE,8,0));
    }

    private static View picker(Context a,String label,String[] options,int current,IntSetter setter) {
        LinearLayout row=row(a,label);
        TextView value=text(a,options[current],15,0xffe6efff);
        value.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        value.setPadding(dp(a,8),0,0,0);
        value.setMaxWidth(dp(a,a.getResources().getConfiguration().screenWidthDp<550?112:200));
        chevron(value);
        row.addView(value);
        row.setFocusable(true);
        int[] choice={current};
        MenuFeedback.click(row,()->{
            Sheet dialog=new Sheet(a);
            LinearLayout panel=catCard(a);
            panel.setBackground(panel(a));
            int p=dp(a,18);
            panel.setPadding(p,p,p,p);
            TextView heading=text(a,label,24,WHITE);
            heading.setTypeface(Typeface.create("sans-serif-light",0));
            heading.setPadding(p,0,0,0);
            panel.addView(heading,F,dp(a,60));
            addDivider(a,panel);
            ScrollView scroll=new ScrollView(a);
            LinearLayout items=new SettingsMenu.SelectionColumn((Activity)a,false);
            scroll.addView(items,F,W);
            panel.addView(scroll,F,W);
            for(int n=0;n<options.length;n++) {
                int index=n;
                TextView option=text(a,options[n],16,n==choice[0]?BLUE:WHITE);
                option.setSelected(n==choice[0]);
                if(n==choice[0]){
                    option.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.ic_console_check,0);
                    if(android.animation.ValueAnimator.areAnimatorsEnabled()){
                        android.graphics.drawable.Drawable tick=option.getCompoundDrawablesRelative()[2].mutate();
                        tick.setAlpha(0);
                        option.post(()->android.animation.ObjectAnimator.ofInt(tick,"alpha",0,255)
                                .setDuration(260).start());
                    }
                }
                option.setPadding(p,0,p,0);
                option.setFocusable(true);
                option.setDefaultFocusHighlightEnabled(false);
                option.setBackground(pressFeedback(a));
                MenuFeedback.click(option,()->{
                    dialog.dismiss();
                    choice[0]=index;
                    value.setText(options[index]);
                    appear(value);
                    setter.set(index);
                });
                items.addView(option,F,dp(a,51));
            }
            dialog.show(panel,Math.min(dp(a,416),a.getResources().getDisplayMetrics().widthPixels-2*p),
                    items.getChildAt(choice[0]));
        });
        return row;
    }

    private static void styleSlider(Context a,Slider slider) {
        slider.setTickVisible(false);
        slider.setThumbRadius(dp(a,8));
        slider.setTrackHeight(dp(a,4));
        slider.setThumbTrackGapSize(0);
        slider.setTrackStopIndicatorSize(0);
        slider.setThumbTintList(ColorStateList.valueOf(WHITE));
        slider.setTrackActiveTintList(ColorStateList.valueOf(BLUE));
        slider.setTrackInactiveTintList(ColorStateList.valueOf(0x48ffffff));
        slider.setHaloRadius(dp(a,14));
        slider.setHaloTintList(ColorStateList.valueOf(0x2da5dcff));
    }

    private static View rowSlider(Context a, String label, float current,
                                  final float min, final float max, final float step,
                                  final FloatSetter onSet) {
        LinearLayout row = row(a, label);
        row.setPadding(dp(a,16),dp(a,5),dp(a,16),dp(a,5));
        final TextView val=text(a,"",15,WHITE);
        com.google.android.material.slider.LabelFormatter format=value->max==100?
                Math.round(value)+"%":String.format(java.util.Locale.US,"%.1f",value);
        val.setText(format.getFormattedValue(current));
        val.setMinWidth(dp(a,max==100?50:36));
        val.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);

        Slider bar = new Slider(a);
        styleSlider(a,bar);
        bar.setContentDescription(label);
        bar.setLabelFormatter(format);
        bar.setValueFrom(min);
        bar.setValueTo(max);
        bar.setStepSize(step);
        bar.setValue(Math.max(min, Math.min(current, max)));
        bar.addOnChangeListener((s, value, fromUser) -> {
            onSet.set(value);
            val.setText(format.getFormattedValue(value));
        });
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                dp(a, a.getResources().getConfiguration().screenWidthDp<760?105:245), ViewGroup.LayoutParams.WRAP_CONTENT);
        barLp.rightMargin = dp(a, 8);
        row.addView(bar, barLp);
        row.addView(val);
        return row;
    }

    public interface Action { void run(); }

    /** Two-line row showing a label and a subtitle. If {@code onClick} is
     *  non-null the entire row is tappable; if null the row is informational
     *  only (e.g. version display). */
    private static View rowAction(final Context a, String label, String subtitle,
                                  final Action onClick) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.VERTICAL);
        int p = dp(a, 14);
        row.setPadding(p + dp(a, 2), p, p + dp(a, 2), p);

        TextView title = new TextView(a);
        title.setText(label);
        title.setTextColor(WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        if(onClick!=null)chevron(title);
        row.addView(title,F,W);

        TextView sub = new TextView(a);
        sub.setText(subtitle);
        sub.setTextColor(SOFT);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setPadding(0, dp(a, 2), 0, 0);
        row.addView(sub);

        if (onClick != null) {
            row.setBackground(pressFeedback(a));
            row.setDefaultFocusHighlightEnabled(false);
            row.setClickable(true);
            row.setFocusable(true);
            MenuFeedback.click(row,onClick::run);
        }
        return row;
    }

    /** Retain native switch semantics and a full touch target around the compact track. */
    private static final class Toggle extends android.widget.CompoundButton {
        private final android.graphics.Paint ink=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private android.animation.ValueAnimator slide;
        private float position;
        Toggle(Context c) {
            super(c,null,0);
            setSoundEffectsEnabled(false);
            setButtonDrawable(null);
            setBackground(null);
            setFocusable(false);
            setClickable(true);
        }
        @Override public CharSequence getAccessibilityClassName(){return "android.widget.Switch";}
        @Override public void setChecked(boolean checked){
            super.setChecked(checked);
            float to=checked?1:0;
            if(slide!=null)slide.cancel();
            if(!isShown() || !isLaidOut() || !android.animation.ValueAnimator.areAnimatorsEnabled()){
                position=to;invalidate();return;
            }
            slide=android.animation.ValueAnimator.ofFloat(position,to);
            slide.setDuration(175);
            slide.setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f));
            slide.addUpdateListener(v->{position=(float)v.getAnimatedValue();invalidate();});
            slide.start();
        }
        @Override protected void onDraw(android.graphics.Canvas canvas){
            float u=getWidth()/48f, cy=getHeight()*.5f;
            ink.setColor(androidx.core.graphics.ColorUtils.blendARGB(0xff566172,0xff85d5ff,position));
            canvas.drawRoundRect(5*u,cy-11*u,48*u,cy+11*u,11*u,11*u,ink);
            ink.setColor(androidx.core.graphics.ColorUtils.blendARGB(0xfff3f6fc,0xff09233a,position));
            canvas.drawCircle((16+21*position)*u,cy,(isPressed()?9:8)*u,ink);
        }
    }

    private static View rowToggle(Context a, String label, boolean current, final BoolSetter onSet) {
        LinearLayout row = row(a, label);
        row.setPadding(dp(a,16),dp(a,3),dp(a,16),dp(a,3));
        row.setMinimumHeight(dp(a,58));
        Toggle sw=new Toggle(a);
        sw.setContentDescription(label);
        sw.setChecked(current);
        row.setSoundEffectsEnabled(false);row.setOnClickListener(v->sw.toggle());row.setFocusable(true);
        sw.setOnCheckedChangeListener((b,v)->{
            MenuFeedback.play(a,MenuFeedback.Cue.SELECT);
            onSet.set(v);
        });
        row.addView(sw,dp(a,48),dp(a,48));
        return row;
    }

}
