package com.example.parsecdemo;

import android.content.*;
import android.graphics.*;
import android.os.BatteryManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.*;
import static com.example.parsecdemo.ConsoleUi.*;

/** Shared, non-interactive system indicators. Observe the battery only while attached. */
final class ConsoleStatus extends LinearLayout {
    private final TextView charge;
    private int percent;
    private final BroadcastReceiver power=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            int level=i.getIntExtra(BatteryManager.EXTRA_LEVEL,-1);
            int max=i.getIntExtra(BatteryManager.EXTRA_SCALE,0);
            if(level<0 || max<=0)return;
            percent=Math.min(100,Math.round(100f*level/max));
            boolean plugged=i.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0;
            charge.setText(percent+"%");
            charge.setContentDescription("Battery "+percent+"%"+(plugged?", plugged in":""));
            charge.setTextColor(plugged?0xff8ef2c2:percent<=15?0xffffae99:WHITE);
            charge.invalidate();
        }
    };
    ConsoleStatus(Context c) {this(c,c.getResources().getDisplayMetrics().density);}
    ConsoleStatus(Context c,float scale) {
        super(c);
        setGravity(Gravity.CENTER_VERTICAL);
        charge=textBattery(c,scale);
        addView(charge,W,W);
        TextClock clock=new TextClock(c);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX,18*scale);
        clock.setTypeface(Typeface.create("sans-serif-light",0));
        clock.setFormat12Hour("h:mm a");clock.setFormat24Hour("HH:mm");
        clock.setTextColor(WHITE);
        clock.setPadding(Math.round(17*scale),0,0,0);
        addView(clock,W,W);
    }
    private TextView textBattery(Context c,float scale){
        TextView v=new TextView(c){
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas){
                super.onDraw(canvas);
                canvas.save();
                canvas.translate(0,getHeight()/2f);
                canvas.scale(scale,scale);
                paint.setColor(getCurrentTextColor());
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.35f);
                canvas.drawRoundRect(1,-5.5f,22,5.5f,2,2,paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRect(24,-2,26,2,paint);
                canvas.drawRect(3.5f,-3,3.5f+16*percent/100f,3,paint);
                canvas.restore();
            }
        };
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX,14*scale);
        v.setPadding(Math.round(32*scale),0,0,0);
        return v;
    }
    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();
        getContext().registerReceiver(power,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }
    @Override protected void onDetachedFromWindow(){
        getContext().unregisterReceiver(power);
        super.onDetachedFromWindow();
    }
}
