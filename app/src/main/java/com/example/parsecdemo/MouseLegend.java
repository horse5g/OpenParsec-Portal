package com.example.parsecdemo;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.function.IntConsumer;

/** Mouse buttons mirror the accessible actions alongside the diagram. */
final class MouseLegend extends View {
    private final IntConsumer choose;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path body=new Path();
    private int binding,focused,pressed;
    private float scale;

    MouseLegend(Context c,IntConsumer choose) {
        super(c);
        this.choose=choose;
        body.addRoundRect(50,36,178,246,62,62,Path.Direction.CW);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
    }

    void binding(int code){binding=code;invalidate();}
    void focus(int code,boolean on) {
        if(on || focused==code)focused=on?code:0;
        invalidate();
    }
    private boolean active(int code) {
        if(pressed!=0 || focused!=0)return code==(pressed!=0?pressed:focused);
        for(int i=0;i<KbmMapper.MAX_COMBO;i++)if(KbmMapper.action(binding,i)==code)return true;
        return false;
    }
    private Paint fill(int color) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        return p;
    }
    private Paint stroke(int color) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.8f);
        p.setColor(color);
        return p;
    }

    @Override protected void onDraw(Canvas c) {
        c.save();
        scale=Math.min(getWidth()/250f,getHeight()/292f);
        c.translate(getWidth()/2f,getHeight()/2f);
        c.scale(scale,scale);
        c.translate(-120,-141);
        c.drawPath(body,fill(0x20bfd7ff));
        c.save();
        c.clipPath(body);
        if(active(301))c.drawRect(50,36,114,127,fill(0x9951aeff));
        if(active(303))c.drawRect(114,36,178,127,fill(0x9951aeff));
        c.restore();
        c.drawPath(body,stroke(0xffc4ddff));
        c.drawLine(50,127,178,127,p);
        c.drawLine(114,36,114,127,p);
        for(int i=0;i<2;i++) {
            float y=94+36*i;
            c.drawRoundRect(36,y,45,y+28,4,4,fill(active(305-i)?ConsoleUi.BLUE:0xff66809e));
        }
        c.drawRoundRect(104,66,124,110,10,10,fill(active(302)?ConsoleUi.BLUE:0xff203452));
        c.drawRoundRect(104,66,124,110,10,10,stroke(ConsoleUi.BLUE));
        for(int i=0;i<4;i++)c.drawLine(110,79+6*i,118,79+6*i,stroke(0xff7799bc));
        for(int i=0;i<2;i++)if(active(306+i)) {
            int y=i==0?57:119;
            float end=y+(i==0?6:-6);
            c.drawLine(108,end,114,y,stroke(ConsoleUi.WHITE));
            c.drawLine(114,y,120,end,p);
        }
        c.translate(114,141);
        for(int code:new int[]{310,309,311,308}) {
            boolean lit=active(code);
            float y=code>=310?-125:-95;
            c.drawLine(-7,y+7,0,y,stroke(lit?ConsoleUi.BLUE:0xff526d8f));
            c.drawLine(0,y,7,y+7,p);
            c.rotate(90);
        }
        c.restore();
    }

    private int hit(MotionEvent e) {
        if(scale==0)return 0;
        float x=(e.getX()-getWidth()/2f)/scale+120;
        float y=(e.getY()-getHeight()/2f)/scale+141;
        if(y<36 && Math.abs(x-114)<26)return 310;
        if(y>247 && Math.abs(x-114)<26)return 311;
        if(y>88 && y<166 && x>24 && x<50)return y<128?305:304;
        if(Math.abs(y-141)<28 && (x<24 || x>178))return x<24?308:309;
        if(x<50 || x>178 || y<36 || y>127)return 0;
        if(Math.abs(x-114)<13)return y<66?306:y>110?307:302;
        return x<114?301:303;
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        switch(e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:pressed=hit(e);break;
            case MotionEvent.ACTION_UP:
                int code=pressed;
                pressed=0;
                if(code!=0 && code==hit(e))choose.accept(code);
                break;
            case MotionEvent.ACTION_CANCEL:pressed=0;break;
        }
        invalidate();
        return true;
    }
}
