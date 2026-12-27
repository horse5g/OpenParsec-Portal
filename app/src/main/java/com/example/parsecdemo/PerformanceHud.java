package com.example.parsecdemo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.widget.TextView;

/** Two bounded traces, redrawn only with the twice-per-second text sample. */
final class PerformanceHud extends TextView {
    private final float[] intervals=new float[60], network=new float[60];
    private final Paint line=new Paint(Paint.ANTI_ALIAS_FLAG);
    private int samples, frames;
    private boolean detailed;
    private final int unit;

    PerformanceHud(Context context) {
        super(context);
        unit=ConsoleUi.dp(context,4);
        line.setStrokeWidth(Math.max(1,unit/3f));
        setBackground(ConsoleUi.shape(context,0xde0a1528,14,0x5277caff));
        mode(false);
    }

    void mode(boolean detail) {
        detailed=detail;
        samples=frames=0;
        setPadding(unit*3,unit*2,unit*3,unit*(detail?10:2));
    }

    void sample(StreamTiming stats,float rtt) {
        frames=stats.intervals(intervals);
        network[samples++%network.length]=rtt;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!detailed) return;
        trace(canvas,intervals,frames,ConsoleUi.BLUE,0);
        trace(canvas,network,samples,0xff91efc8,1);
    }

    private void trace(Canvas canvas,float[] data,int count,int color,int side) {
        int n=Math.min(data.length,count);
        float width=(getWidth()-unit*8)/2f, left=unit*3+side*(width+2*unit);
        float base=getHeight()-unit*2, step=width/(data.length-1);
        line.setColor(0x50ffffff);
        canvas.drawLine(left,base,left+width,base,line);
        line.setColor(color);
        float last=0;
        for(int i=0;i<n;i++) {
            float value=data[(count-n+i)%data.length];
            float y=base-unit*6*Math.min(1,value/50f);
            if (i>0 && Float.isFinite(last) && Float.isFinite(y))
                canvas.drawLine(left+(i-1)*step,last,left+i*step,y,line);
            last=y;
        }
    }
}
