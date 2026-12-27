package com.example.parsecdemo;

import java.util.Arrays;

/** Main-thread controller translation. Mouse velocity is sampled at display rate. */
final class KbmMapper implements VirtualGamepad.Listener {
    // 0..14 are the Parsec button IDs. Remaining entries are triggers and
    // negative/positive directions for LX, LY, RX and RY respectively.
    static final String[] CONTROLS = {
        "Cross", "Circle", "Square", "Triangle", "Create", "PS", "Options", "L3", "R3",
        "L1", "R1", "D-pad up", "D-pad down", "D-pad left", "D-pad right", "L2", "R2",
        "Left stick  ←", "Left stick  →", "Left stick  ↑", "Left stick  ↓",
        "Right stick  ←", "Right stick  →", "Right stick  ↑", "Right stick  ↓"
    };
    static final int MOUSE=300, WHEEL_UP=306, WHEEL_DOWN=307, LEFT=308, RIGHT=309, UP=310, DOWN=311;
    static final int[] DEFAULTS={
        44,224,21,8,43,0,41,225,9,20,6,82,81,80,79,MOUSE+3,MOUSE+1,
        4,7,26,22,LEFT,RIGHT,UP,DOWN
    };
    static final String[] NAMES=new String[DOWN+1];
    static {
        NAMES[0]="Unbound";
        for(int i=0;i<26;i++) NAMES[4+i]=String.valueOf((char)('A'+i));
        for(int i=0;i<10;i++) NAMES[30+i]=String.valueOf((i+1)%10);
        // USB keyboard usages are discontinuous after F12. The SDK header
        // names F1–F19. The native transport also accepts numeric usages.
        for(int i=0;i<12;i++) {
            NAMES[58+i]="F"+(i+1);
            NAMES[104+i]="F"+(i+13);
        }
        names(40,"Enter","Esc","Backspace","Tab","Space","-","=","[","]","\\",null,";","'","`",",",".","/","Caps Lock");
        names(73,"Insert","Home","Page up","Delete","End","Page down","→","←","↓","↑");
        names(224,"Ctrl","Shift","Alt","Win");
        names(MOUSE+1,"Left click","Middle click","Right click","Mouse 4","Mouse 5",
                "Scroll up","Scroll down","Mouse ←","Mouse →","Mouse ↑","Mouse ↓");
    }
    private static void names(int start,String... labels) {
        System.arraycopy(labels,0,NAMES,start,labels.length);
    }
    // Three 9-bit actions fit in one preference. Legacy single-action codes
    // are unchanged. Movement is continuous and only valid on its own.
    static final int MAX_COMBO=3;
    static int action(int binding,int index) { return (binding >>> (index*9)) & 511; }
    static boolean modifier(int code){return code>=224 && code<=227;}
    static boolean valid(int binding) {
        if(binding<0 || binding>>>27!=0)return false;
        if(binding==0)return true;
        for(int i=0;i<MAX_COMBO && binding>>>(9*i)!=0;i++) {
            int c=action(binding,i);
            if(c==0 || c>=NAMES.length || NAMES[c]==null || (binding>=512 && c>=LEFT))return false;
            for(int j=0;j<i;j++)if(action(binding,j)==c)return false;
        }
        return true;
    }
    static int combine(int[] codes,int count) {
        if(count<1 || count>MAX_COMBO)throw new IllegalArgumentException();
        int result=0,index=0;
        for(int pass=0;pass<2;pass++)for(int i=0;i<count;i++) {
            int c=codes[i];
            if(c<=0 || c>=LEFT)throw new IllegalArgumentException();
            if(modifier(c)==(pass==0))result|=c<<(9*index++);
        }
        if(!valid(result))throw new IllegalArgumentException();
        return result;
    }
    static String name(int binding) {
        if(binding<512)return NAMES[binding];
        StringBuilder result=new StringBuilder();
        for(int i=0;i<MAX_COMBO;i++) {
            int code=action(binding,i);
            if(code==0)break;
            if(i>0)result.append(" + ");
            result.append(NAMES[code]);
        }
        return result.toString();
    }
    interface Output {
        void key(int code,boolean pressed);
        void click(int button,boolean pressed);
        void scroll(int ticks);
        void move(int dx,int dy);
        void requestTick();
    }
    private final Output out;
    private final int[] mapping;
    private final int[] held=new int[NAMES.length];
    private final boolean[] down=new boolean[CONTROLS.length];
    private final float[] velocity=new float[CONTROLS.length];
    private boolean moving;
    private float x,y,remX,remY;
    private long previous;

    KbmMapper(int[] bindings,Output output) {
        mapping=bindings;
        out=output;
    }

    @Override public void onButton(int button,boolean pressed) {
        update(button,pressed?32767:0);
    }
    @Override public void onAxis(int axis,int value) {
        if(axis>=4) update(15+axis-4,value);
        else {
            update(17+axis*2,Math.max(0,-value));
            update(18+axis*2,Math.max(0,value));
        }
    }

    private void update(int slot,int value) {
        int code=mapping[slot];
        if(code==0)return;
        if(code>=LEFT && code<=DOWN) {
            float strength=Math.max(0,Math.min(1,(value-3000)/29767f));
            strength*=strength;
            if(velocity[slot]==strength)return;
            velocity[slot]=strength;
            x=y=0;
            for(int i=0;i<velocity.length;i++) {
                switch(mapping[i]) {
                    case LEFT: x-=velocity[i];break;
                    case RIGHT:x+=velocity[i];break;
                    case UP:y-=velocity[i];break;
                    case DOWN:y+=velocity[i];break;
                }
            }
            if(x==0 && y==0) {previous=0;remX=remY=0;}
            else if(!moving) {moving=true;out.requestTick();}
            return;
        }
        // Separate engage and release thresholds prevent jitter around a bind.
        int engage=slot>=17?12000:6500;
        boolean pressed=value>=(down[slot]?engage*2/3:engage);
        if(down[slot]==pressed)return;
        down[slot]=pressed;
        for(int i=0;i<MAX_COMBO;i++) {
            int component=action(code,pressed?i:MAX_COMBO-1-i);
            if(component!=0)send(component,pressed);
        }
    }

    private void send(int code,boolean pressed) {
        if(pressed ? ++held[code]!=1 : --held[code]!=0)return;
        if(code==WHEEL_UP || code==WHEEL_DOWN) {
            if(pressed)out.scroll(code==WHEEL_UP?1:-1);
        } else if(code>MOUSE) out.click(code-MOUSE,pressed);
        else out.key(code,pressed);
    }

    void tick(long now) {
        moving=false;
        if(x==0 && y==0)return;
        float dt=previous==0?1f/60:Math.max(0,Math.min(.032f,(now-previous)*1e-9f));
        previous=now;
        float speed=dt*1050f/(float)Math.max(1,Math.hypot(x,y));
        remX+=x*speed; remY+=y*speed;
        int dx=Math.round(remX),dy=Math.round(remY);
        remX-=dx; remY-=dy;
        if(dx!=0 || dy!=0)out.move(dx,dy);
        moving=true;
        out.requestTick();
    }

    void release() {
        for(int i=0;i<down.length;i++) if(down[i])update(i,0);
        moving=false;
        Arrays.fill(velocity,0);
        x=y=remX=remY=0;
        previous=0;
    }
}
