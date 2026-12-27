package com.example.parsecdemo;

import android.app.Activity;
import android.content.Context;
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
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;

/** A single settings panel shared by the home screen and stream. */
public final class SettingsPanel {
    public interface OnCloseListener { void onClose(); }
    public static FrameLayout build(Activity a, Settings s, OnCloseListener close) {
        return build(a,s,close,0);
    }
    static FrameLayout build(Activity a, Settings s, OnCloseListener onClose,int initial) {
        FrameLayout dim=new FrameLayout(a);
        dim.setClickable(true);
        dim.setBackgroundColor(a instanceof ParsecActivity?0xfa0c1424:0xba040a15);
        LinearLayout inside=catCard(a);
        boolean small=a.getResources().getConfiguration().screenWidthDp<700;
        int side=dp(a,small?18:62);
        inside.setPadding(side,dp(a,18),side,dp(a,20));
        dim.addView(inside,F,F);
        LinearLayout top=new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=text(a,"Settings",31,WHITE);
        title.setTypeface(Typeface.create("sans-serif-light",0));
        top.addView(title,new LinearLayout.LayoutParams(0,W,1));
        if(!small) {
            top.addView(controlHint(a,"Select",KbmButtonIcon.CROSS));
            top.addView(controlHint(a,"Back",KbmButtonIcon.CIRCLE));
        }
        top.addView(icon(a,R.drawable.ic_close,11,"Close",onClose::onClose),dp(a,47),dp(a,47));
        inside.addView(top,F,dp(a,72));
        LinearLayout split=new LinearLayout(a);
        split.setPadding(0,dp(a,19),0,0);
        inside.addView(split,new LinearLayout.LayoutParams(F,0,1));
        ScrollView left=new ScrollView(a);
        left.setVerticalScrollBarEnabled(false);
        LinearLayout tabs=catCard(a);
        left.addView(tabs,F,W);
        split.addView(left,dp(a,small?131:229),F);
        View separator=new View(a);
        separator.setBackgroundColor(0x2cffffff);
        LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(1,F);
        line.leftMargin=line.rightMargin=dp(a,small?11:31);
        split.addView(separator,line);
        ScrollView right=new ScrollView(a);
        right.setScrollbarFadingEnabled(false);
        split.addView(right,new LinearLayout.LayoutParams(0,F,1));
        LinearLayout page=catCard(a);
        right.addView(page,F,W);
        LinearLayout controller = catCard(a);
        controller.addView(rowToggle(a, "Built-in controller",
                s.physicalController(), s::physicalController));
        addDivider(a, controller);
        controller.addView(rowAction(a, "DualSense passthrough",
                DualSenseLink.enabled(a) ? "Paired · Manage PC and adaptive triggers" : "Pair the Windows helper over Wi-Fi",
                () -> a.startActivity(new android.content.Intent(a, DualSenseActivity.class))));
        addDivider(a, controller);
        controller.addView(rowAction(a, "Test controller", "Check buttons, sticks and triggers locally",
                () -> a.startActivity(new android.content.Intent(a, ControllerCheckActivity.class))));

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
        LinearLayout interact = catCard(a);
        interact.addView(rowPicker(a, "Mouse Movement",
                new String[]{"Touchpad", "Direct"},
                new String[]{Settings.CURSOR_TOUCHPAD, Settings.CURSOR_DIRECT},
                s.cursorMode(), s::cursorMode));
        addDivider(a, interact);
        interact.addView(rowPicker(a, "Right Click Position",
                new String[]{"First Finger", "Middle", "Second Finger"},
                new String[]{Settings.RIGHTCLICK_FIRST, Settings.RIGHTCLICK_MIDDLE, Settings.RIGHTCLICK_SECOND},
                s.rightClickPosition(), s::rightClickPosition));
        addDivider(a, interact);
        interact.addView(rowSlider(a, "Cursor Scale", s.cursorScale(), 0.1f, 4f, 0.1f, s::cursorScale));
        addDivider(a, interact);
        interact.addView(rowSlider(a, "Mouse Sensitivity", s.mouseSensitivity(), 0.1f, 4f, 0.1f, s::mouseSensitivity));
        addDivider(a, interact);
        interact.addView(rowSlider(a, "Scroll Sensitivity", s.scrollSensitivity(), 1f, 10f, 1f, s::scrollSensitivity));

        // Graphics
        LinearLayout graphics = catCard(a);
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
        addDivider(a, graphics);
        graphics.addView(rowToggle(a, "Low Latency Video",
                s.lowLatency(), s::lowLatency));
        addDivider(a, graphics);
        graphics.addView(rowToggle(a, "Experimental Renderer",
                s.experimentalRenderer(), s::experimentalRenderer));
        graphics.addView(rowToggle(a, "EGL Presentation Timing",
                s.presentationTiming(), s::presentationTiming));
        graphics.addView(rowNote(a,"For the experimental renderer with Low Latency Video. Turn off for previous EGL timing. Renderer changes apply to new sessions."));
        addDivider(a, graphics);
        graphics.addView(rowToggle(a, "Force Software Decoder",
                s.decoderCompatibility(), s::decoderCompatibility));
        addDivider(a, graphics);
        graphics.addView(rowToggle(a, "Show Performance Stats",
                s.showStats(), s::showStats));
        addDivider(a, graphics);
        graphics.addView(rowToggle(a, "Detailed Performance Stats",
                s.detailedStats(), s::detailedStats));
        graphics.addView(rowNote(a,"Adds timing graphs and audio diagnostics when stats are visible."));

        // Appearance
        LinearLayout appearance = catCard(a);
        FlowBackdrop preview=new FlowBackdrop(a);
        FrameLayout sample=new FrameLayout(a);
        sample.setBackground(shape(a,0xff060a14,14,0));
        sample.setClipToOutline(true);
        sample.addView(preview,F,F);
        LinearLayout caption=catCard(a);
        caption.setPadding(dp(a,18),0,0,0);
        caption.setGravity(Gravity.CENTER_VERTICAL);
        caption.addView(text(a,"Theme color",13,SOFT));
        TextView colorName=text(a,s.palette().label,24,WHITE);
        caption.addView(colorName);
        sample.addView(caption,F,F);
        appearance.addView(sample,F,dp(a,small?82:104));
        LinearLayout swatches=new LinearLayout(a);
        swatches.setGravity(Gravity.CENTER_VERTICAL);
        for(MenuTheme theme:MenuTheme.values()){
            View swatch=new ColorSwatch(a,theme);
            swatch.setSelected(s.palette()==theme);
            swatch.setOnClickListener(v->{
                for(int i=0;i<swatches.getChildCount();i++){
                    View item=swatches.getChildAt(i);
                    item.setSelected(item==v);
                }
                colorName.setText(theme.label);
                s.palette(theme);
                preview.refresh();
                if(a instanceof HostListActivity home)home.refreshTheme();
            });
            swatches.addView(swatch,new LinearLayout.LayoutParams(0,dp(a,56),1));
        }
        appearance.addView(swatches,F,dp(a,72));
        addDivider(a,appearance);
        appearance.addView(rowToggle(a,"Background motion",s.menuMotion(),enabled->{
            s.menuMotion(enabled);
            preview.refresh();
            if(a instanceof HostListActivity home)home.refreshTheme();
        }));
        addDivider(a,appearance);
        appearance.addView(rowToggle(a,"Game artwork as background",s.gameArtwork(),s::gameArtwork));
        addDivider(a,appearance);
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
        LinearLayout misc = catCard(a);
        if (a instanceof ParsecActivity session) {
            LinearLayout delay=row(a,"Audio delay");
            delay.setPadding(dp(a,16),0,dp(a,16),0);
            Slider bar=new Slider(a);
            bar.setValueFrom(0);
            bar.setValueTo(1000);
            bar.setStepSize(25);
            bar.setValue(session.audioDelayMs());
            bar.setContentDescription("Audio delay in milliseconds");
            bar.setLabelFormatter(value->value==0?"Off":Math.round(value)+" ms");
            bar.setThumbTintList(ColorStateList.valueOf(WHITE));
            bar.setTrackActiveTintList(ColorStateList.valueOf(BLUE));
            bar.setTrackInactiveTintList(ColorStateList.valueOf(0x55ffffff));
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
            addDivider(a,misc);
        }
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            misc.addView(rowToggle(a, "Low Latency Wi-Fi", s.wifiLatency(), s::wifiLatency));
            misc.addView(rowNote(a, "Only while streaming. May use more battery."));
            addDivider(a, misc);
        }
        misc.addView(rowToggle(a, "Never Show Overlay", s.noOverlay(), s::noOverlay));
        addDivider(a, misc);
        misc.addView(rowToggle(a, "Hide Status Bar", s.hideStatusBar(), s::hideStatusBar));
        addDivider(a, misc);
        misc.addView(rowToggle(a, "Show Keyboard Button", s.showKeyboardButton(), s::showKeyboardButton));

        LinearLayout about = catCard(a);
        about.addView(rowAction(a, "OpenParsec Portal", "v" + BuildConfig.VERSION_NAME, null));


        about.addView(rowNote(a,"Android port by NomadsGalaxy  ·  Based on OpenParsec by hugeBlack"));
        String[] names={"Controller","Mouse and touch","Graphics","Appearance","Stream controls","About"};
        int[] icons={R.drawable.ic_console_pad,R.drawable.ic_console_pointer,R.drawable.ic_console_display,
                R.drawable.ic_console_theme,R.drawable.ic_console_sliders,R.drawable.ic_console_info};
        LinearLayout[] sections={controller,interact,graphics,appearance,misc,about};
        for(int i=0;i<names.length;i++) {
            final int section=i;
            TextView tab=text(a,names[i],small?14:17,WHITE);
            tab.setPadding(dp(a,14),0,dp(a,10),0);
            if(!small) leading(tab,icons[i],21,WHITE,13);
            tab.setBackground(states(a,0,8));
            tab.setDefaultFocusHighlightEnabled(false);
            tab.setFocusable(true);
            tab.setOnClickListener(v->{
                if(tab.isSelected()) {page.requestFocus(View.FOCUS_RIGHT);return;}
                for(int n=0;n<tabs.getChildCount();n++) {
                    TextView t=(TextView)tabs.getChildAt(n);
                    t.setSelected(t==tab);
                    t.setTextColor(t==tab?WHITE:SOFT);
                }
                if(!tab.isInTouchMode() && !tab.hasFocus())tab.requestFocus();
                page.removeAllViews();
                TextView heading=text(a,names[section],20,WHITE);
                heading.setPadding(dp(a,16),0,0,0);
                page.addView(heading,F,dp(a,53));
                page.addView(sections[section],F,W);
                right.scrollTo(0,0);
                appear(page);
            });
            tab.setOnFocusChangeListener((v,f)->{if(f && !tab.isSelected()) tab.performClick();});
            tabs.addView(tab,F,dp(a,57));
        }
        View first=tabs.getChildAt(initial);
        first.performClick();
        first.post(first::requestFocusFromTouch);
        appear(inside);
        if (android.os.Build.VERSION.SDK_INT>=33) registerBack(dim,onClose);
        return dim;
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
            float x=getWidth()/2f,y=getHeight()/2f,r=Math.min(Math.min(x,y)*.60f,dp(getContext(),17));
            paint.setShader(tint);paint.setStyle(android.graphics.Paint.Style.FILL);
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
                    c.drawLine(x-r*.42f,y,x-r*.11f,y+r*.31f,paint);
                    c.drawLine(x-r*.11f,y+r*.31f,x+r*.43f,y-r*.30f,paint);
                }
            }
        }
    }
    private static LinearLayout catCard(Context a) {
        LinearLayout l=new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private static void addDivider(Context a, LinearLayout parent) {
        View v = new View(a);
        v.setBackgroundColor(0x30ccdeff);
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
        row.setBackground(states(a,0,9));
        row.setGravity(Gravity.CENTER_VERTICAL);
        int p = dp(a, 14);
        row.setPadding(p + dp(a, 2), p, p + dp(a, 2), p);

        TextView t = new TextView(a);
        t.setText(label);
        t.setTextColor(WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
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

    private static View picker(Context a,String label,String[] options,int current,IntSetter setter) {
        LinearLayout row=row(a,label);
        TextView value=text(a,options[current]+"    ›",15,BLUE);
        row.addView(value);
        row.setFocusable(true);
        int[] choice={current};
        row.setOnClickListener(v->{
            Sheet dialog=new Sheet(a);
            LinearLayout panel=catCard(a);
            panel.setBackground(panel(a));
            int p=dp(a,18);
            panel.setPadding(p,p,p,p);
            TextView heading=text(a,label,21,WHITE);
            heading.setPadding(p,0,0,0);
            panel.addView(heading,F,dp(a,53));
            ScrollView scroll=new ScrollView(a);
            LinearLayout items=catCard(a);
            scroll.addView(items,F,W);
            panel.addView(scroll,F,W);
            for(int n=0;n<options.length;n++) {
                int index=n;
                TextView option=text(a,options[n]+(n==choice[0]?"    ✓":""),16,n==choice[0]?BLUE:WHITE);
                option.setPadding(p,0,p,0);
                option.setFocusable(true);
                option.setDefaultFocusHighlightEnabled(false);
                option.setBackground(states(a,0,10));
                option.setOnClickListener(b->{
                    dialog.dismiss();
                    choice[0]=index;
                    value.setText(options[index]+"    ›");
                    setter.set(index);
                });
                items.addView(option,F,dp(a,51));
            }
            dialog.show(panel,Math.min(dp(a,416),a.getResources().getDisplayMetrics().widthPixels-2*p),
                    items.getChildAt(choice[0]));
        });
        return row;
    }

    private static View rowSlider(Context a, String label, float current,
                                  final float min, final float max, final float step,
                                  final FloatSetter onSet) {
        LinearLayout row = row(a, label);
        final TextView val = new TextView(a);
        val.setTextColor(WHITE);
        val.setText(String.format(java.util.Locale.US, "%.1f", current));
        val.setMinWidth(dp(a, 36));
        val.setGravity(Gravity.END);

        Slider bar = new Slider(a);
        bar.setThumbTintList(ColorStateList.valueOf(WHITE));
        bar.setTrackActiveTintList(ColorStateList.valueOf(BLUE));
        bar.setTrackInactiveTintList(ColorStateList.valueOf(0x55ffffff));
        bar.setValueFrom(min);
        bar.setValueTo(max);
        bar.setStepSize(step);
        bar.setValue(Math.max(min, Math.min(current, max)));
        bar.addOnChangeListener((s, value, fromUser) -> {
            onSet.set(value);
            val.setText(String.format(java.util.Locale.US, "%.1f", value));
        });
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                dp(a, a.getResources().getConfiguration().screenWidthDp<700?105:200), ViewGroup.LayoutParams.WRAP_CONTENT);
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
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        row.addView(title);

        TextView sub = new TextView(a);
        sub.setText(subtitle);
        sub.setTextColor(SOFT);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setPadding(0, dp(a, 2), 0, 0);
        row.addView(sub);

        if (onClick != null) {
            row.setBackground(states(a,0,9));
            row.setDefaultFocusHighlightEnabled(false);
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> onClick.run());
        }
        return row;
    }

    private static View rowToggle(Context a, String label, boolean current, final BoolSetter onSet) {
        LinearLayout row = row(a, label);
        row.setPadding(dp(a,16),dp(a,3),dp(a,16),dp(a,3));
        row.setMinimumHeight(dp(a,54));
        final MaterialSwitch sw = new MaterialSwitch(a);
        sw.setChecked(current);
        sw.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},
                new int[]{0xff7ecbff,0xff475366}));
        sw.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},
                new int[]{0xff102945,WHITE}));
        row.setOnClickListener(v->sw.toggle());row.setFocusable(true); sw.setFocusable(false);
        sw.setOnCheckedChangeListener((b, v) -> onSet.set(v));
        row.addView(sw);
        return row;
    }

}
