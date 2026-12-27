package com.example.parsecdemo;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import static android.view.MotionEvent.*;
import android.widget.*;
import static com.example.parsecdemo.ConsoleUi.*;

/** Session overlay. Work on a copy so Back cancels a partial layout. */
final class KbmPanel extends FrameLayout {
    private final Activity a;
    private final int[][] presets=new int[Settings.PRESETS][];
    private final TextView[] slots=new TextView[Settings.PRESETS];
    private final TextView preview,combo,apply;
    private int[] bindings;
    private int active,comboCount;
    private final int[] chord=new int[KbmMapper.MAX_COMBO];
    private boolean combining,previewing;
    private final TextView[] choices=new TextView[KbmMapper.NAMES.length];
    private final LinearLayout header,picker;
    private static final String[] GROUPS={"Keyboard","Mouse","Navigation","Function keys","Shortcuts"};
    private final TextView[] tabs=new TextView[GROUPS.length];
    private final LinearLayout[] pages=new LinearLayout[GROUPS.length];
    private final int[] category=new int[choices.length];
    private final ScrollView keyScroll;
    private int page;
    private final MouseLegend mouse;
    private final TextView title,detect,hint,save;
    private final KbmDiagram diagram;
    private final Runnable close;
    private final KbmCapture capture=new KbmCapture();
    private boolean resumeListening;
    private final boolean small;
    private int selected;

    KbmPanel(Activity activity,Settings settings,Runnable close,Runnable saved) {
        super(activity);
        a=activity;
        this.close=close;
        active=settings.kbmPreset();
        for(int i=0;i<presets.length;i++)presets[i]=settings.kbmBindings(i);
        bindings=presets[active];
        small=getResources().getConfiguration().screenWidthDp<760;
        setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{0xff142544,0xff0b1629,0xff07101f}));
        setClickable(true);
        LinearLayout layout=column();
        int h=d(small?10:26);
        layout.setPadding(h,d(small?6:12),h,d(small?4:10));
        addView(layout,F,F);
        header=line();
        TextView name=text(a,"KBM mappings",small?21:29,WHITE);
        name.setTypeface(Typeface.create("sans-serif-light",0));
        name.setSingleLine();
        name.setAutoSizeTextTypeUniformWithConfiguration(12,small?21:29,1,android.util.TypedValue.COMPLEX_UNIT_DIP);
        header.addView(name,flex());
        if(!small)header.addView(text(a,"Preset",14,SOFT),d(58),F);
        for(int i=0;i<slots.length;i++) {
            final int index=i;
            TextView slot=slots[i]=button(Integer.toString(i+1),()->usePreset(index));
            slot.setContentDescription("Preset "+(i+1));
            slot.setBackground(states(a,0x15ffffff,10));
            header.addView(slot,d(small?30:40),d(40));
            header.addView(new Space(a),d(4),1);
        }
        preview=button("Preview",()->setPreview(!previewing));
        header.addView(preview,d(small?65:98),d(43));
        detect=button("",this::toggleListening);
        detect.setBackground(states(a,0x19ffffff,22));
        header.addView(detect,d(small?94:132),d(43));
        TextView reset=button("Reset",()->{
            System.arraycopy(KbmMapper.DEFAULTS,0,bindings,0,bindings.length);
            select(selected);
        });
        header.addView(reset,d(small?45:72),d(43));
        header.addView(button("Cancel",close),d(small?52:72),d(43));
        header.addView(new Space(a),d(9),1);
        save=pill(a,"Save",()->{
            settings.savePresets(active,presets);
            saved.run();
            close.run();
        });
        header.addView(save,d(small?74:106),d(43));
        layout.addView(header,F,d(54));
        diagram=new KbmDiagram(a,this::select,slot->pick(slot,false));
        LinearLayout.LayoutParams area=new LinearLayout.LayoutParams(F,0,1);
        area.setMargins(0,d(12),0,d(5));
        layout.addView(diagram,area);

        picker=column();
        picker.setVisibility(GONE);
        int inset=small?0:d(64);
        picker.setPadding(inset,0,inset,0);
        layout.addView(picker,new LinearLayout.LayoutParams(F,0,1));
        LinearLayout heading=line();
        TextView back=button("←  Controller",this::back);
        back.setBackground(states(a,0x19ffffff,22));
        heading.addView(back,d(small?105:140),d(42));
        title=text(a,"",small?17:23,WHITE);
        title.setGravity(Gravity.CENTER);
        title.setSingleLine();
        title.setAutoSizeTextTypeUniformWithConfiguration(11,small?17:23,1,android.util.TypedValue.COMPLEX_UNIT_DIP);
        heading.addView(title,flex());
        combo=button("Combo",this::toggleCombo);
        combo.setBackground(states(a,0x19ffffff,20));
        choices[0]=button("Unbind",()->assign(0));
        heading.addView(choices[0],d(small?60:80),d(42));
        heading.addView(combo,d(small?78:108),d(42));
        apply=pill(a,"Apply",()->{
            if(comboCount>=2)assign(KbmMapper.combine(chord,comboCount));
        });
        LinearLayout.LayoutParams ok=new LinearLayout.LayoutParams(d(small?74:104),d(42));
        ok.leftMargin=d(8);
        heading.addView(apply,ok);
        picker.addView(heading,F,d(small?48:60));

        LinearLayout nav=line();
        picker.addView(nav,F,d(small?40:54));
        keyScroll=new ScrollView(a);
        keyScroll.setFocusable(false);
        keyScroll.setVerticalScrollBarEnabled(false);
        LinearLayout stack=column();
        keyScroll.addView(stack,F,W);
        picker.addView(keyScroll,new LinearLayout.LayoutParams(F,0,1));
        if(!small)nav.addView(new KbmButtonIcon(a,KbmButtonIcon.L1),d(30),d(30));
        for(int i=0;i<tabs.length;i++) {
            final int index=i;
            tabs[i]=button(GROUPS[i],()->switchPage(index));
            tabs[i].setBackground(states(a,0,19));
            LinearLayout.LayoutParams size=flex();
            size.setMargins(d(2),d(5),d(2),d(5));
            nav.addView(tabs[i],size);
            pages[i]=column();
            pages[i].setVisibility(GONE);
            pages[i].setPadding(0,d(small?4:16),0,0);
            stack.addView(pages[i],F,W);
        }

        if(!small)nav.addView(new KbmButtonIcon(a,KbmButtonIcon.R1),d(30),d(30));
        page=0;
        keyRow(53,30,31,32,33,34,35,36,37,38,39,45,46,42);
        keyRow(43,20,26,8,21,23,28,24,12,18,19,47,48,49);
        keyRow(57,4,22,7,9,10,11,13,14,15,51,52,40);
        keyRow(225,29,27,6,25,5,17,16,54,55,56);
        keyRow(41,227,224,226,44);
        page=1;
        LinearLayout mouseBody=line();
        pages[1].addView(mouseBody,F,W);
        mouse=new MouseLegend(a,this::choose);
        mouseBody.addView(mouse,new LinearLayout.LayoutParams(0,d(small?230:332),.32f));
        LinearLayout mouseKeys=column();
        mouseBody.addView(mouseKeys,new LinearLayout.LayoutParams(0,W,.68f));
        group(mouseKeys,"Buttons");
        row(mouseKeys,301,302,303);
        row(mouseKeys,304,305);
        group(mouseKeys,"Scroll wheel");
        row(mouseKeys,306,307);
        group(mouseKeys,"Pointer movement");
        row(mouseKeys,308,309,310,311);
        page=2;
        group(pages[page],"Editing and navigation");
        keyRow(73,74,75);
        keyRow(76,77,78);
        group(pages[page],"Arrow keys");
        keyRow(80,82,81,79);
        page=3;
        group(pages[page],"F1 – F12");
        keyRow(58,59,60,61,62,63);
        keyRow(64,65,66,67,68,69);
        group(pages[page],"F13 – F24");
        keyRow(104,105,106,107,108,109);
        keyRow(110,111,112,113,114,115);
        page=4;
        shortcuts();
        hint=text(a,"",small?12:15,SOFT);
        hint.setSingleLine();
        hint.setAutoSizeTextTypeUniformWithConfiguration(10,small?12:15,1,android.util.TypedValue.COMPLEX_UNIT_DIP);
        layout.addView(hint,F,d(36));
        usePreset(active);
        showMode();
        post(()->{if(capture.listening())detect.requestFocusFromTouch();});
        if(android.os.Build.VERSION.SDK_INT>=33)SettingsPanel.registerBack(this,this::back);
        appear(layout);
    }

    private void usePreset(int next) {
        if(previewing)setPreview(false);
        active=next;
        bindings=presets[next];
        for(int i=0;i<slots.length;i++) {
            slots[i].setSelected(active==i);
            slots[i].setTextColor(active==i?BLUE:WHITE);
        }
        select(selected);
    }

    private void setPreview(boolean enabled) {
        if(enabled)resumeListening=capture.listening();
        previewing=enabled;
        capture.listen(!enabled && resumeListening);
        diagram.preview(enabled);
        preview.setSelected(enabled);
        preview.setText(enabled?"Done":"Preview");
        showMode();
        if(enabled)preview.requestFocusFromTouch();
        else if(capture.listening())detect.requestFocusFromTouch();
        else diagram.focus(selected);
    }

    void toggleListening() {
        if(previewing) {
            setPreview(false);
            return;
        }
        if(picker.getVisibility()==VISIBLE) {
            showDiagram(true);
            return;
        }
        capture.listen(!capture.listening());
        showMode();
        (capture.listening()?detect:save).requestFocusFromTouch();
    }

    void back() {
        if(previewing)setPreview(false);
        else if(picker.getVisibility()==VISIBLE)showDiagram(resumeListening);
        else close.run();
    }

    private void showMode() {
        detect.setVisibility(previewing?GONE:VISIBLE);
        if(previewing) {
            hint.setText("Live preview   •   Test buttons, sticks and triggers locally.   •   Mic mute or Done to exit");
            return;
        }
        boolean listening=capture.listening();
        detect.setSelected(listening);
        detect.setText(listening?"●  Listening":"Detect input");
        detect.setTextColor(listening?BLUE:WHITE);
        detect.setContentDescription(listening?"Stop listening":"Detect input");
        hint.setGravity(Gravity.CENTER);
        hint.setText(listening
                ?"Press a control or tap it on the controller or in the list.    •    Mic mute to browse"
                :"Choose a control to change its binding.    •    Mic mute to detect input");
    }

    boolean captureKey(KeyEvent e) {
        if(previewing && GamepadInputHandler.isControllerKey(e)) {
            diagram.monitor.handleKeyEvent(e);
            return true;
        }
        if(!GamepadInputHandler.isControllerKey(e) || e.getAction()==KeyEvent.ACTION_MULTIPLE)return false;
        int code=e.getKeyCode();
        if(picker.getVisibility()==VISIBLE && (code==KeyEvent.KEYCODE_BUTTON_L1 || code==KeyEvent.KEYCODE_BUTTON_R1)) {
            if(e.getAction()==KeyEvent.ACTION_DOWN && e.getRepeatCount()==0) {
                int count=combining?4:tabs.length;
                switchPage((page+count+(code==KeyEvent.KEYCODE_BUTTON_L1?-1:1))%count);
                tabs[page].requestFocusFromTouch();
            }
            return true;
        }
        int slot=code==KeyEvent.KEYCODE_BUTTON_L2?15:code==KeyEvent.KEYCODE_BUTTON_R2?16:
                GamepadInputHandler.mapKey(code);
        return handleCapture(capture.key(slot,e.getAction()==KeyEvent.ACTION_DOWN,e.getRepeatCount()>0));
    }

    boolean captureMotion(MotionEvent e) {
        if(previewing && diagram.monitor.handleMotionEvent(e))return true;
        if(e.getActionMasked()!=ACTION_MOVE || !e.isFromSource(InputDevice.SOURCE_JOYSTICK))return false;
        boolean z=GamepadInputHandler.usesZ(e.getDevice());
        return handleCapture(capture.motion(e.getAxisValue(AXIS_HAT_X),e.getAxisValue(AXIS_HAT_Y),
                Math.max(e.getAxisValue(AXIS_LTRIGGER),e.getAxisValue(AXIS_BRAKE)),
                Math.max(e.getAxisValue(AXIS_RTRIGGER),e.getAxisValue(AXIS_GAS)),
                e.getAxisValue(AXIS_X),e.getAxisValue(AXIS_Y),
                e.getAxisValue(z?AXIS_Z:AXIS_RX),e.getAxisValue(z?AXIS_RZ:AXIS_RY)));
    }

    private boolean handleCapture(int result) {
        if(result>=0)pick(result,true);
        return result!=KbmCapture.PASS;
    }

    private void pick(int slot,boolean detected) {
        resumeListening=detected || capture.listening();
        capture.listen(false);
        select(slot);
        header.setVisibility(GONE);
        diagram.setVisibility(GONE);
        picker.setVisibility(VISIBLE);
        combining=false;
        int first=KbmMapper.action(bindings[slot],0);
        switchPage(category[first]);
        updatePicker();
        TextView target=choices[first];
        target.requestFocusFromTouch();
        target.post(()->{
            if(target.isFocused())target.requestRectangleOnScreen(
                    new android.graphics.Rect(0,0,target.getWidth(),target.getHeight()),true);
        });
        appear(picker);
    }

    private void toggleCombo() {
        if(page==4)switchPage(0);
        combining=!combining;
        comboCount=0;
        if(combining && bindings[selected]>=512) {
            for(int i=0;i<chord.length;i++) {
                int c=KbmMapper.action(bindings[selected],i);
                if(c!=0)chord[comboCount++]=c;
            }
        }
        updatePicker();
    }

    private void choose(int code) {
        if(!combining) {
            assign(code);
            return;
        }
        for(int i=0;i<comboCount;i++)if(chord[i]==code) {
            System.arraycopy(chord,i+1,chord,i,comboCount-i-1);
            comboCount--;
            updatePicker();
            return;
        }
        if(code==0 || code>=KbmMapper.LEFT || comboCount==chord.length)return;
        chord[comboCount++]=code;
        updatePicker();
    }

    private void updatePicker() {
        int binding=combining?(comboCount==0?0:KbmMapper.combine(chord,comboCount)):bindings[selected];
        tabs[4].setEnabled(!combining);
        tabs[4].setAlpha(combining?.35f:1f);
        choices[0].setVisibility(combining?GONE:VISIBLE);
        mouse.binding(binding);
        combo.setSelected(combining);
        combo.setText(combining?"Single":"Combo");
        apply.setVisibility(combining?VISIBLE:GONE);
        apply.setEnabled(comboCount>=2);
        apply.setAlpha(comboCount>=2?1f:.4f);
        for(int code=0;code<choices.length;code++) {
            TextView key=choices[code];
            if(key==null)continue;
            boolean bound=binding==0?!combining && code==0:code!=0 &&
                    (KbmMapper.action(binding,0)==code || KbmMapper.action(binding,1)==code || KbmMapper.action(binding,2)==code);
            boolean available=!combining || (code!=0 && code<KbmMapper.LEFT && (comboCount<chord.length || bound));
            key.setSelected(bound);
            key.setTextColor(bound?BLUE:WHITE);
            key.setEnabled(available);
            key.setAlpha(available?1f:.35f);
        }
        title.setText(directionName(KbmMapper.CONTROLS[selected])+"   →   "+
                (combining && comboCount==0?"Choose keys":directionName(KbmMapper.name(binding))));
        hint.setText(combining?"Choose 2 or 3 actions across categories. Tap again to remove.    •    Apply to assign"
                :"Select a key or use Combo to build a shortcut.    •    Circle to go back");
    }

    private void assign(int code) {
        bindings[selected]=code;
        showDiagram(resumeListening);
    }

    private void showDiagram(boolean listen) {
        capture.listen(listen);
        picker.setVisibility(GONE);
        header.setVisibility(VISIBLE);
        diagram.setVisibility(VISIBLE);
        select(selected);
        showMode();
        diagram.reveal();
        if(listen)detect.requestFocusFromTouch();
        else diagram.focus(selected);
        appear(diagram);
    }

    private int d(int v){return dp(a,v);}
    private LinearLayout column(){
        LinearLayout l=new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    private LinearLayout line(){
        LinearLayout l=new LinearLayout(a);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    private LinearLayout.LayoutParams flex(){return new LinearLayout.LayoutParams(0,F,1);}
    private TextView button(String title,Runnable action) {
        TextView t=text(a,title,small?13:15,WHITE);
        t.setGravity(Gravity.CENTER);
        t.setFocusable(true);
        t.setDefaultFocusHighlightEnabled(false);
        t.setBackground(states(a,0,9));
        t.setOnClickListener(v->action.run());
        return t;
    }
    private void switchPage(int index) {
        if(index==4 && combining)return;
        page=index;
        for(int i=0;i<tabs.length;i++) {
            tabs[i].setSelected(i==page);
            tabs[i].setTextColor(i==page?BLUE:SOFT);
            pages[i].setVisibility(i==page?VISIBLE:GONE);
        }
        keyScroll.scrollTo(0,0);
        appear(pages[page]);
    }

    private void group(LinearLayout parent,String name) {
        TextView heading=text(a,name,small?12:15,BLUE);
        heading.setPadding(d(5),0,0,0);
        parent.addView(heading,F,d(small?25:36));
    }

    private void shortcuts() {
        String[] labels={"Switch windows","Show desktop","Task Manager",
                "Copy","Paste","Undo","Select all","Save file","Toggle full screen"};
        int[][] keys={{226,43},{227,7},{224,225,41},{224,6},{224,25},{224,29},{224,4},{224,22},{226,40}};
        for(int i=0;i<labels.length;i+=3) {
            LinearLayout strip=line();
            for(int j=i;j<i+3;j++) {
                int binding=KbmMapper.combine(keys[j],keys[j].length);
                TextView shortcut=button(labels[j]+"\n"+KbmMapper.name(binding),()->assign(binding));
                shortcut.setContentDescription(labels[j]);
                shortcut.setBackground(states(a,0x19ffffff,12));
                shortcut.setLineSpacing(d(7),1);
                LinearLayout.LayoutParams size=flex();
                size.setMargins(d(5),d(5),d(5),d(5));
                strip.addView(shortcut,size);
            }
            pages[page].addView(strip,F,d(small?70:104));
        }
    }

    private void keyRow(int... codes) { row(pages[page],codes); }
    private void row(LinearLayout parent,int... codes) {
        LinearLayout line=line();
        for(int code:codes) {
            TextView key=button(KbmMapper.NAMES[code],()->choose(code));
            choices[code]=key;
            category[code]=page;
            if(page==1)key.setOnFocusChangeListener((v,f)->mouse.focus(code,f));
            key.setBackground(states(a,0x19ffffff,9));
            key.setSingleLine();
            key.setAutoSizeTextTypeUniformWithConfiguration(d(9),d(small?14:16),1,android.util.TypedValue.COMPLEX_UNIT_PX);
            LinearLayout.LayoutParams size=flex();
            int m=d(3);
            size.setMargins(m,m,m,m);
            if(code==42 || code==57 || code==40 || code==225)size.weight=1.9f;
            if(code==43)size.weight=1.45f;
            if(code==44)size.weight=5;
            line.addView(key,size);
        }
        parent.addView(line,F,d(small?40:page==1?54:page==2?76:65));
    }
    private void select(int slot) {
        selected=slot;
        diagram.show(slot,bindings);
    }

    private static String directionName(String label) {
        return label.replace("  "," ").replace("←","left").replace("→","right")
                .replace("↑","up").replace("↓","down");
    }
}
