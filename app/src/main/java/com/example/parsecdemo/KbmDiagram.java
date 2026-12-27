package com.example.parsecdemo;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.util.function.IntConsumer;
import static com.example.parsecdemo.ConsoleUi.*;

/** The controller is a separate vector drawable. The selection overlay and
 * touch hit testing use the same 480 x 330 viewport as the original art. */
final class KbmDiagram extends FrameLayout implements GamepadBridge.Output {
    private static final float[][] ANCHORS={
        {378,138.5f},{410.5f,106},{345.5f,106},{378,73.5f},
        {136,57.5f},{240,163},{344,57.5f},{169.5f,167},{310.5f,167},
        {91.5f,34},{388.5f,34},{102,81},{102,131},{76,106},{128,106},
        {112,23.5f},{368,23.5f},
        {145,167},{194,167},{169.5f,142.5f},{169.5f,191.5f},
        {286,167},{335,167},{310.5f,142.5f},{310.5f,191.5f}
    };
    private static final String[] NAMES={
        "Cross","Circle","Square","Triangle","Create","PS","Options","Left stick press","Right stick press",
        "Left bumper","Right bumper","D-pad up","D-pad down","D-pad left","D-pad right","Left trigger","Right trigger",
        "Left stick left","Left stick right","Left stick up","Left stick down",
        "Right stick left","Right stick right","Right stick up","Right stick down"
    };
    private final LinearLayout[] rows=new LinearLayout[ANCHORS.length];
    private final TextView[] bindings=new TextView[ANCHORS.length];
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path line=new Path();
    private final Drawable pad;
    private final ScrollView scroll;
    private final LinearLayout list;
    private final IntConsumer select,pick;
    private final float unit;
    private float left,top,scale;
    private int selected,pressed=-1;
    private boolean preview;
    private final boolean[] down=new boolean[15];
    private final float[] axes=new float[6];
    private final RectF meter=new RectF();
    private final GamepadBridge local=new GamepadBridge(this);
    final GamepadInputHandler monitor=new GamepadInputHandler(local.physical);

    void preview(boolean on) {
        if(on==preview)return;
        preview=on;
        if(on)monitor.start(getContext());
        else monitor.stop();
        for(int i=0;i<rows.length;i++) {
            rows[i].setFocusable(!on);
            rows[i].setSelected(!on && selected==i);
        }
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        preview(false);
        super.onDetachedFromWindow();
    }
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if(!focus && preview)monitor.release();
    }
    @Override public int button(int id,int button,boolean pressed) {
        down[button]=pressed;
        rows[button].setSelected(pressed);
        postInvalidateOnAnimation();
        return 0;
    }
    @Override public int axis(int id,int axis,int value) {
        axes[axis]=value/32767f;
        if(axis>=4)rows[15+axis-4].setSelected(value>6500);
        else {
            rows[17+2*axis].setSelected(value< -12000);
            rows[18+2*axis].setSelected(value>12000);
        }
        postInvalidateOnAnimation();
        return 0;
    }
    @Override public void unplug(int id) {}


    KbmDiagram(Context context,IntConsumer select,IntConsumer pick) {
        super(context);
        this.select=select;
        this.pick=pick;
        unit=getResources().getDisplayMetrics().density;
        pad=context.getDrawable(R.drawable.dualsense_front);
        setWillNotDraw(false);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        scroll=new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFocusable(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        list=new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list,F,W);
        addView(scroll);
        group("Buttons",0,1,2,3);
        group("Shoulders",9,10,15,16);
        group("System",4,6,5);
        group("Directional pad",11,12,13,14);
        group("Left stick",7,19,20,17,18);
        group("Right stick",8,23,24,21,22);
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->{
            // Follow the nearest visible control while the user scrolls by touch.
            View current=rows[selected];
            int mid=current.getTop()+current.getHeight()/2;
            if(!preview && isInTouchMode() && (mid<y || mid>y+v.getHeight())) {
                int edge=mid<y?y+current.getHeight()/2:y+v.getHeight()-current.getHeight()/2;
                int best=selected,distance=Integer.MAX_VALUE;
                for(int i=0;i<rows.length;i++) {
                    int dy=Math.abs(rows[i].getTop()+rows[i].getHeight()/2-edge);
                    if(dy<distance){best=i;distance=dy;}
                }
                if(best!=selected)select.accept(best);
            }
            invalidate();
        });
    }

    private void group(String name,int... slots) {
        Context ctx=getContext();
        TextView header=text(ctx,name,14,BLUE);
        header.setPadding(dp(ctx,12),0,0,0);
        list.addView(header,F,dp(ctx,36));
        for(int slot:slots) {
            LinearLayout row=rows[slot]=new LinearLayout(ctx);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(ctx,12),0,dp(ctx,14),0);
            row.setBackground(states(ctx,0,10));
            row.setFocusable(true);
            row.setDefaultFocusHighlightEnabled(false);
            row.setOnFocusChangeListener((v,f)->{if(f)select.accept(slot);});
            row.setOnClickListener(v->{if(!preview)pick.accept(slot);});
            row.addView(new KbmButtonIcon(ctx,slot),dp(ctx,28),dp(ctx,28));
            TextView label=label(NAMES[slot],WHITE,16);
            label.setPadding(dp(ctx,10),0,dp(ctx,3),0);
            row.addView(label,new LinearLayout.LayoutParams(0,F,1.45f));
            TextView binding=bindings[slot]=label("",BLUE,15);
            binding.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
            row.addView(binding,new LinearLayout.LayoutParams(0,F,1));
            list.addView(row,F,dp(ctx,47));
        }
    }

    private TextView label(String name,int color,int size) {
        TextView t=text(getContext(),name,size,color);
        t.setSingleLine();
        t.setAutoSizeTextTypeUniformWithConfiguration(9,size,1,TypedValue.COMPLEX_UNIT_DIP);
        return t;
    }

    void show(int slot,int[] codes) {
        selected=slot;
        for(int i=0;i<rows.length;i++) {
            rows[i].setSelected(slot==i);
            String name=KbmMapper.name(codes[i]);
            if(!name.contentEquals(bindings[i].getText())) {
                boolean combo=codes[i]>=512;
                bindings[i].setSingleLine(!combo);
                bindings[i].setMaxLines(combo?2:1);
                bindings[i].setText(name);
                rows[i].setContentDescription(KbmMapper.CONTROLS[i]+", "+name);
            }
        }
        invalidate();
    }

    void reveal() {
        View row=rows[selected];
        int y=scroll.getScrollY();
        if(row.getTop()<y || row.getBottom()>y+scroll.getHeight())
            scroll.scrollTo(0,row.getTop()-(scroll.getHeight()-row.getHeight())/2);
    }

    void focus(int slot){rows[slot].requestFocusFromTouch();}

    @Override protected void onMeasure(int wSpec,int hSpec) {
        int w=MeasureSpec.getSize(wSpec),h=MeasureSpec.getSize(hSpec);
        setMeasuredDimension(w,h);
        int width=Math.round(Math.max(w*.33f,Math.min(w*.41f,300*unit)));
        scroll.measure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),hSpec);
    }

    @Override protected void onLayout(boolean changed,int l,int t,int r,int b) {
        int w=scroll.getMeasuredWidth();
        scroll.layout(0,0,w,getHeight());
        float gap=Math.min(50*unit,getWidth()*.05f);
        scale=Math.min((getWidth()-w-gap)/480,getHeight()/330f);
        left=(getWidth()+w+gap-480*scale)/2;
        top=(getHeight()-330*scale)/2;
        pad.setBounds(Math.round(left),Math.round(top),Math.round(left+480*scale),Math.round(top+330*scale));
    }

    float anchorX(int slot){return left+ANCHORS[slot][0]*scale;}
    float anchorY(int slot){return top+ANCHORS[slot][1]*scale;}

    @Override protected void onDraw(Canvas c) {
        pad.draw(c);
        if(preview) {
            drawPreview(c);
            return;
        }
        int slot=pressed>=0?pressed:selected;
        View row=rows[slot];
        float x=anchorX(slot),y=anchorY(slot);
        float radius=scale*(slot>=17?9:slot==9 || slot==10 || slot==15 || slot==16?10:slot<4?18:15);
        float fromY=row.getTop()+row.getHeight()/2f-scroll.getScrollY();
        if(slot==selected && fromY>=0 && fromY<=getHeight()) {
            float start=scroll.getRight(),end=x-radius;
            // Route the longer links through clear space on the touchpad or
            // below the sticks, leaving the other buttons and PS mark readable.
            float lane=y;
            if(slot<4 || slot==6)lane=top+46*scale;
            if(slot==10 || slot==16)lane=top+9*scale;
            if(slot==8 || slot>=21)lane=top+226*scale;
            float stem=start+14*unit;
            float bend=Math.min(Math.abs(fromY-lane),Math.max(0,Math.min(left+42*scale,end-8*unit)-stem));
            line.rewind();
            line.moveTo(start,fromY);
            line.lineTo(stem,fromY);
            line.lineTo(stem+bend,lane);
            float endY=y;
            if(slot==1) {
                // Reach Circle from above Triangle.
                end=x;
                endY=y-radius;
                line.lineTo(end,lane);
            } else if(lane!=y) {
                float run=Math.min(Math.abs(lane-y),125*scale);
                line.lineTo(end-12*scale-run,lane);
                line.lineTo(end-12*scale,y);
            }
            line.lineTo(end,endY);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(4*unit);
            paint.setColor(0xb509182e);
            c.drawPath(line,paint);
            paint.setStrokeWidth(1.6f*unit);
            paint.setColor(0xff93dfff);
            c.drawPath(line,paint);
            paint.setStyle(Paint.Style.FILL);
            c.drawCircle(start,fromY,3.2f*unit,paint);
            c.drawCircle(end,endY,3.2f*unit,paint);
        }
        highlight(c,x,y,radius);
    }

    private void drawPreview(Canvas c) {
        for(int slot=0;slot<down.length;slot++)if(down[slot])
            highlight(c,anchorX(slot),anchorY(slot),scale*(slot<4?18:slot==7||slot==8?27:14));
        for(int side=0;side<2;side++) {
            float x=anchorX(7+side),y=anchorY(7+side);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xff9be7ff);
            c.drawCircle(x+22*scale*axes[side*2],y+22*scale*axes[side*2+1],6*scale,paint);
            float amount=axes[4+side];
            if(amount>.01f)highlight(c,anchorX(15+side),anchorY(15+side),scale*(7+amount*8));
            float start=x-42*scale,base=top+252*scale;
            meter.set(start,base,start+84*scale,base+6*scale);
            paint.setColor(0x554f81b9);
            c.drawRoundRect(meter,3*scale,3*scale,paint);
            meter.right=start+amount*84*scale;
            paint.setColor(BLUE);
            c.drawRoundRect(meter,3*scale,3*scale,paint);
            paint.setTextSize(13*scale);
            paint.setTextAlign(Paint.Align.CENTER);
            c.drawText(side==0?"L2":"R2",x,base-9*scale,paint);
        }
    }

    private void highlight(Canvas c,float x,float y,float radius) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x553daeff);
        c.drawCircle(x,y,radius,paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(6*unit);
        paint.setColor(0x441589ff);
        c.drawCircle(x,y,radius,paint);
        paint.setStrokeWidth(1.8f*unit);
        paint.setColor(0xff9ae7ff);
        c.drawCircle(x,y,radius,paint);
    }

    private int hit(float x,float y) {
        float limit=22*scale;
        int best=-1;
        for(int i=0;i<rows.length;i++) {
            float dx=x-anchorX(i),dy=y-anchorY(i);
            if(dx*dx+dy*dy<limit*limit) {
                limit=(float)Math.hypot(dx,dy);
                best=i;
            }
        }
        return best;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if(preview)return true;
        switch(e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed=hit(e.getX(),e.getY());
                if(pressed<0)return false;
                invalidate();
                break;
            case MotionEvent.ACTION_UP:
                int slot=pressed;
                pressed=-1;
                if(slot>=0 && hit(e.getX(),e.getY())==slot)rows[slot].performClick();
                invalidate();
                break;
            case MotionEvent.ACTION_CANCEL:
                pressed=-1;
                invalidate();
                break;
        }
        return true;
    }
}
