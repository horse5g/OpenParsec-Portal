package com.example.parsecdemo;

/** One controller gesture selects one binding. Never turn the rest of that
 * gesture into picker navigation, even if the user assigns a key by touch. */
final class KbmCapture {
    private boolean listening=true;
    private boolean heldAxis;
    private int capturedKeys;
    private int axisSlot=-1;

    boolean listening() { return listening; }
    void listen(boolean enable) { listening=enable; }

    static final int PASS=-1, CONSUME=-2;

    int key(int slot,boolean down,boolean repeat) {
        if(slot<0)return PASS;
        int bit=1<<slot;
        if(!down) {
            if((capturedKeys & bit)==0)return PASS;
            capturedKeys &= ~bit;
            return CONSUME;
        }
        if(repeat)return listening || (capturedKeys & bit)!=0 ? CONSUME : PASS;
        // Some controllers also send a key for a hat or analog trigger.
        if(heldAxis && slot==axisSlot) {
            capturedKeys |= bit;
            return CONSUME;
        }
        if(!listening)return PASS;
        capturedKeys |= bit;
        listening=false;
        return slot;
    }

    int motion(float hatX,float hatY,float lt,float rt,float lx,float ly,float rx,float ry) {
        float left=Math.max(Math.abs(lx),Math.abs(ly));
        float right=Math.max(Math.abs(rx),Math.abs(ry));
        float stick=Math.max(left,right);
        float hat=Math.max(Math.abs(hatX),Math.abs(hatY));
        float trigger=Math.max(lt,rt);
        if(heldAxis) {
            if(stick<.25f && hat<.25f && trigger<.15f) {
                heldAxis=false;
                axisSlot=-1;
            }
            return CONSUME;
        }
        int slot;
        if(hat>.5f)slot=Math.abs(hatX)>Math.abs(hatY) ? (hatX<0?13:14) : (hatY<0?11:12);
        else if(trigger>.35f)slot=lt>rt?15:16;
        else if(stick>.65f) {
            float x=left>=right?lx:rx, y=left>=right?ly:ry;
            slot=(left>=right?17:21)+(Math.abs(x)>Math.abs(y)?(x<0?0:1):(y<0?2:3));
        } else return listening ? CONSUME : PASS;

        boolean duplicate=(capturedKeys & (1<<slot))!=0;
        if(!listening && !duplicate)return PASS;
        heldAxis=true;
        axisSlot=slot;
        if(duplicate)return CONSUME;
        listening=false;
        return slot;
    }
}
