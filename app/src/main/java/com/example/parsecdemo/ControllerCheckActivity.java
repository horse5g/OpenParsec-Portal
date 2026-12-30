package com.example.parsecdemo;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.*;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.Locale;

/** Local preview of the values that would be sent to the stream. */
public final class ControllerCheckActivity extends Activity implements GamepadBridge.Output {
    private final GamepadBridge bridge = new GamepadBridge(this);
    private final GamepadInputHandler controller = new GamepadInputHandler(bridge.physical);
    private final int[] axes = new int[6];
    private final boolean[] down = new boolean[15];
    private final String[] names = {"Cross", "Circle", "Square", "Triangle", "Create", "PS",
            "Options", "L3", "R3", "L1", "R1", "Up", "Down", "Left", "Right"};
    private String last = "Press a button or move a stick";
    private View preview;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        FrameLayout layout = ConsoleUi.scene(this,true);
        preview = new View(this) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private void text(Canvas c, String s, int x, int y, int size, int color) {
                paint.setTextSize(size);
                paint.setColor(color);
                paint.setTextAlign(Paint.Align.CENTER);
                c.drawText(s, x, y, paint);
            }
            private void stick(Canvas c, int x, int index) {
                float a = axes[index]/32767f, b = axes[index+1]/32767f;
                paint.setColor(0x65070e1e);
                c.drawCircle(x, 203, 81, paint);
                paint.setColor(0xff607997);
                c.drawLine(x-81,203,x+81,203,paint);
                c.drawLine(x,122,x,284,paint);
                paint.setColor(down[7+index/2] ? 0xffffffff : 0xfface0ff);
                c.drawCircle(x+67*a,203+67*b,14,paint);
                text(c, String.format(Locale.US, "%+.2f    %+.2f",a,b),x,314,17,0xffd5e4f5);
                int trigger = axes[4+index/2];
                paint.setColor(0x80526c87);
                c.drawRoundRect(x-80,340,x+80,350,5,5,paint);
                paint.setColor(0xff6dcaff);
                c.drawRoundRect(x-80,340,x-80+160*trigger/32767f,350,5,5,paint);
                text(c,(index==0 ? "L2   " : "R2   ")+Math.round(100f*trigger/32767)+"%",x,378,16,0xfface0ff);
            }
            @Override protected void onDraw(Canvas c) {
                float s=Math.min(getWidth()/940f,getHeight()/490f);
                c.translate((getWidth()-940*s)/2,(getHeight()-490*s)/2);
                c.scale(s,s);
                text(c,"Controller test",470,44,26,0xffffffff);
                text(c,"Local preview  ·  Gamepad 1",470,77,16,0xffafc7e5);
                stick(c,177,0);
                stick(c,763,2);
                for (int i=0;i<names.length;i++) {
                    int x=470+100*(i%3-1), y=146+50*(i/3);
                    paint.setColor(down[i] ? 0xffb6e4ff : 0x26c2d9ff);
                    c.drawRoundRect(x-46,y-20,x+46,y+20,18,18,paint);
                    text(c,names[i],x,y+6,16,down[i] ? 0xff0e2138 : 0xffe1eeff);
                }
                text(c,last,470,432,20,0xffffffff);
                text(c,bridge.status(),470,463,15,0xffafc7e5);
            }
        };
        layout.addView(preview,-1,-1);
        TextView close = new TextView(this);
        close.setText("‹  Back");
        close.setTextColor(0xfface0ff);
        close.setTextSize(18);
        close.setGravity(Gravity.CENTER);
        MenuFeedback.click(close,this::finish);
        float d = getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams backPos=new FrameLayout.LayoutParams((int)(108*d),(int)(46*d));
        backPos.leftMargin=(int)(18*d);backPos.topMargin=(int)(8*d);
        layout.addView(close,backPos);
        TextView link = new TextView(this);
        link.setText("DualSense  ›");
        link.setTextColor(0xfface0ff);
        link.setTextSize(16);
        link.setPadding((int)(12*d),0,(int)(12*d),0);
        ConsoleUi.leading(link,R.drawable.ic_console_link,20,ConsoleUi.BLUE,6);
        link.setGravity(Gravity.CENTER);
        MenuFeedback.click(link,() -> startActivity(new android.content.Intent(this, DualSenseActivity.class),ConsoleUi.fadeOptions(this)));
        FrameLayout.LayoutParams linkPos=new FrameLayout.LayoutParams((int)(160*d),(int)(46*d),Gravity.END);
        linkPos.rightMargin=(int)(12*d);linkPos.topMargin=(int)(8*d);
        layout.addView(link,linkPos);
        if(getResources().getConfiguration().screenWidthDp>=1000) {
            FrameLayout.LayoutParams pos=new FrameLayout.LayoutParams(-2,(int)(60*d),Gravity.END);
            pos.rightMargin=(int)(183*d);
            layout.addView(new ConsoleStatus(this),pos);
        }
        ConsoleUi.interactive(close); ConsoleUi.interactive(link);
        close.setBackground(ConsoleUi.states(this,0,10));link.setBackground(ConsoleUi.states(this,0,10));
        setContentView(layout);
        ConsoleUi.appear(preview);
    }

    @Override public int axis(int id, int axis, int value) {
        axes[axis] = value;
        preview.postInvalidateOnAnimation();
        return 0;
    }
    @Override public int button(int id, int button, boolean pressed) {
        last = names[button] + (pressed ? " pressed" : " released");
        down[button] = pressed;
        preview.postInvalidateOnAnimation();
        return 0;
    }
    @Override public void unplug(int id) {}
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        return controller.handleKeyEvent(e) || super.dispatchKeyEvent(e);
    }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent e) {
        return controller.handleMotionEvent(e) || super.dispatchGenericMotionEvent(e);
    }
    @Override protected void onResume() {
        super.onResume();
        controller.start(this);
    }
    @Override protected void onPause() {
        controller.stop();
        bridge.disconnect();
        super.onPause();
    }
}
