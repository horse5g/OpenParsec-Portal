package com.example.parsecdemo;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Controller glyphs shared by the launcher, settings, session menu and mapper. */
final class KbmButtonIcon extends View {
    static final int CROSS=0,CIRCLE=1,SQUARE=2,TRIANGLE=3,L1=9,R1=10;
    private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int slot;
    private final Path shape=new Path();

    KbmButtonIcon(Context context,int slot) {
        super(context);
        this.slot=slot;
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setStrokeJoin(Paint.Join.ROUND);
        ink.setTextAlign(Paint.Align.CENTER);
        ink.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        setDuplicateParentStateEnabled(true);
    }

    @Override protected void onDraw(Canvas c) {
        c.save();
        c.translate(getWidth()/2f,getHeight()/2f);
        c.scale(getWidth()/28f,getHeight()/28f);
        int color=isSelected()?ConsoleUi.BLUE:ConsoleUi.WHITE;
        ink.setColor(color);
        ink.setStrokeWidth(1.6f);
        ink.setStyle(Paint.Style.STROKE);
        if(slot<4) {
            ink.setColor(0x88bdd3ef);
            c.drawCircle(0,0,11.7f,ink);
            ink.setColor(color);
            switch(slot) {
                case 0:
                    c.drawLine(-4.5f,-4.5f,4.5f,4.5f,ink);
                    c.drawLine(4.5f,-4.5f,-4.5f,4.5f,ink);
                    break;
                case 1:c.drawCircle(0,0,6,ink);break;
                case 2:c.drawRect(-5,-5,5,5,ink);break;
                case 3:
                    shape.rewind();
                    shape.moveTo(0,-6.5f);shape.lineTo(6.5f,5);shape.lineTo(-6.5f,5);shape.close();
                    c.drawPath(shape,ink);
                    break;
            }
        } else if(slot==4 || slot==6) {
            if(slot==4) {
                for(int i=-1;i<=1;i++) {
                    c.save();c.rotate(i*34);
                    c.drawLine(0,-6,0,-11,ink);
                    c.restore();
                }
                c.drawRoundRect(-3,0,3,11,3,3,ink);
            } else for(int i=-1;i<=1;i++)c.drawLine(-8,i*5,8,i*5,ink);
        } else if(slot>=11 && slot<=14) {
            c.rotate(slot==11?0:slot==12?180:slot==13?-90:90);
            for(int i=0;i<4;i++) {
                ink.setColor(i==0?color:0xff637997);
                ink.setStyle(i==0?Paint.Style.FILL:Paint.Style.STROKE);
                shape.rewind();
                shape.moveTo(-3.4f,-11);shape.lineTo(3.4f,-11);shape.lineTo(3.4f,-5);
                shape.lineTo(0,-2);shape.lineTo(-3.4f,-5);shape.close();
                c.drawPath(shape,ink);
                c.rotate(90);
            }
        } else if(slot>=17) {
            ink.setColor(0x99bdd3ef);
            c.drawCircle(0,0,11.7f,ink);
            int dir=(slot-17)%4;
            c.rotate(dir==0?-90:dir==1?90:dir==2?0:180);
            ink.setColor(color);
            c.drawCircle(0,3,4,ink);
            c.drawLine(0,-8,-4,-4,ink);c.drawLine(0,-8,4,-4,ink);
        } else {
            if(slot<=8)c.drawCircle(0,0,11.7f,ink);
            else c.drawRoundRect(-12,-8.5f,12,8.5f,slot>=15?7:3,slot>=15?7:3,ink);
            ink.setTextSize(11.5f);
            ink.setStyle(Paint.Style.FILL);
            c.drawText(KbmMapper.CONTROLS[slot],0,4,ink);
        }
        c.restore();
    }
}
