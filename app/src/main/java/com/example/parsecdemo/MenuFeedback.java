package com.example.parsecdemo;

import android.app.Activity;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.animation.Animation;
import android.view.animation.ScaleAnimation;

import static com.example.parsecdemo.ConsoleUi.*;

/** Short, app-local UI effects. No audio focus, system volume changes or streaming callbacks. */
final class MenuFeedback {
    enum Cue { MOVE, SELECT, BACK, PAGE }
    private static SoundPool pool;
    private static int tick,accept;
    private static long last;
    private static java.lang.ref.WeakReference<View> pressed=new java.lang.ref.WeakReference<>(null);
    private static boolean ready;
    private static int loaded;
    static void prepare(Context c) {
        if(pool!=null || !new Settings(c).menuSounds())return;
        try {
            pool=new SoundPool.Builder().setMaxStreams(2).setAudioAttributes(
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
            pool.setOnLoadCompleteListener((p,id,status)->{if(status==0)ready=++loaded==2;});
            tick=pool.load(c,R.raw.menu_focus,1);
            accept=pool.load(c,R.raw.menu_accept,1);
        } catch(RuntimeException ignored){ready=false;}
    }
    static void play(Context c,Cue cue){
        Settings s=new Settings(c);
        if(!s.menuSounds() || s.menuVolume()==0)return;
        if(pool==null)prepare(c);
        long now=SystemClock.uptimeMillis();
        if(!ready || now-last<(cue==Cue.MOVE?95:45))return;
        last=now;
        float gain=s.menuVolume()*.01f*(cue==Cue.MOVE?.72f:1f);
        float rate=switch(cue){case MOVE->1.05f; case BACK->.69f; case PAGE->.84f; case SELECT->1f;};
        pool.play(cue==Cue.MOVE || cue==Cue.BACK?tick:accept,gain,gain,1,0,rate);
    }
    // Only watch focus inside the menu. Never listen to game keys or text entry.
    static void bind(View root) {
        prepare(root.getContext());
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            private final ViewTreeObserver.OnGlobalFocusChangeListener focus=(old,next)->{
                if(next!=null && old!=null && root.hasFocus() && root.hasWindowFocus()
                        && next.isShown() && !(next instanceof android.widget.EditText))
                    play(root.getContext(),Cue.MOVE);
            };
            public void onViewAttachedToWindow(View v){v.getViewTreeObserver().addOnGlobalFocusChangeListener(focus);}
            public void onViewDetachedFromWindow(View v){v.getViewTreeObserver().removeOnGlobalFocusChangeListener(focus);}
        });
    }
    static void key(Activity a,KeyEvent e) {
        if(e.getAction()==KeyEvent.ACTION_UP){
            View button=pressed.get();
            if(button!=null)button.post(()->{if(pressed.get()==button)pressed.clear();});
            return;
        }
        if(e.getAction()!=KeyEvent.ACTION_DOWN || e.getRepeatCount()!=0)return;
        pressed.clear();
        switch(e.getKeyCode()){
            case KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                View v=a.getCurrentFocus();
                if(v==null || v instanceof android.widget.EditText)return;
                pressed=new java.lang.ref.WeakReference<>(v);
                play(a,Cue.SELECT);
                if(!android.animation.ValueAnimator.areAnimatorsEnabled())return;
                float size=v.getWidth()>a.getResources().getDisplayMetrics().widthPixels*.35f?.985f:.945f;
                ScaleAnimation press=new ScaleAnimation(1,size,1,size,
                        Animation.RELATIVE_TO_SELF,.5f,Animation.RELATIVE_TO_SELF,.5f);
                press.setDuration(85);press.setRepeatMode(Animation.REVERSE);press.setRepeatCount(1);
                v.startAnimation(press);
            }
            case KeyEvent.KEYCODE_BUTTON_B,KeyEvent.KEYCODE_BACK -> play(a,Cue.BACK);
            case KeyEvent.KEYCODE_BUTTON_L1,KeyEvent.KEYCODE_BUTTON_R1 -> play(a,Cue.PAGE);
        }
    }
    static void click(View v,Runnable action) {
        v.setSoundEffectsEnabled(false);
        v.setOnClickListener(b->{
            // Some menus activate on key-up, after the press cue has already finished.
            if(pressed.get()!=b)play(b.getContext(),Cue.SELECT);
            pressed.clear();
            action.run();
        });
    }
}
