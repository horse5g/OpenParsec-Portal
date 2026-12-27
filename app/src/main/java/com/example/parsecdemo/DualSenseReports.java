package com.example.parsecdemo;

/** Only adaptive triggers cross the return channel. No arbitrary HID writes. */
final class DualSenseReports {
    static final int INPUT = 64, OUTPUT = 23;
    static final int ATTACHED=1, DETACHED=2;

    // Only send control frames after a paired helper advertises support
    // in its zero-ID heartbeat. Earlier helpers still get HID reports only.
    static int attachment(byte[] status) {
        if (status.length!=OUTPUT || status[0]!=0 || status[1]!='P' ||
                status[2]!='A' || status[3]!='D') return 0;
        return status[4]==ATTACHED || status[4]==DETACHED ? status[4] : 0;
    }
    static byte[] control(int state) {
        if(state!=ATTACHED && state!=DETACHED) throw new IllegalArgumentException();
        byte[] report=new byte[INPUT];
        report[1]='P';report[2]='A';report[3]='D';report[4]=(byte)state;
        return report;
    }

    // A synthetic idle report. No menu keys, motion or touches are forwarded.
    static byte[] neutral() {
        byte[] data=new byte[INPUT];
        data[0]=1;
        data[1]=data[2]=data[3]=data[4]=(byte)128;
        data[8]=8; // centered D-pad
        data[33]=data[37]=(byte)128; // both touch contacts up
        return data;
    }

    // One per HID connection. Mask transient device gaps and focus loss
    // with neutral keep-alives while the local device is reopened.
    static final class Input {
        private final byte[] idle=neutral();
        private long lastReport, lastIdle;
        volatile boolean holding;

        Input(long now) { lastReport=now; }

        byte[] next(long now, boolean suspended, byte[] data, int count) throws java.io.IOException {
            boolean valid=count==INPUT && data[0]==1;
            if (valid) lastReport=now;
            if (suspended || now-lastReport>=100) {
                if (holding && now-lastIdle<100) return null;
                holding=true;
                idle[7]++;
                lastIdle=now;
                return idle;
            }
            if (!valid) return null;
            holding=false;
            return data;
        }
    }
    static final class Mic {
        private boolean held;
        boolean consume(byte[] data,int n) {
            if(n!=INPUT || data[0]!=1) return false;
            boolean pressed=(data[10]&4)!=0;
            data[10]&=~4;
            boolean edge=pressed && !held;
            held=pressed;
            return edge;
        }
    }

    static byte[] off() {
        byte[] report = new byte[48];
        report[0] = 2;
        report[1] = 12;
        report[11] = report[22] = 5;
        return report;
    }

    static byte[] triggers(byte[] frame) {
        return triggers(frame,new byte[48]);
    }

    static byte[] triggers(byte[] frame,byte[] report) {
        if (frame.length!=OUTPUT || (frame[0]&~12)!=0 || frame[0]==0) return null;
        java.util.Arrays.fill(report,(byte)0);
        report[0] = 2;
        report[1] = frame[0];
        if ((frame[0] & 4) != 0) copy(frame, 1, report, 11);
        if ((frame[0] & 8) != 0) copy(frame, 12, report, 22);
        return report;
    }

    private static void copy(byte[] src, int from, byte[] dest, int to) {
        switch (src[from] & 255) {
            case 0x01: case 0x02: case 0x05: case 0x06:
            case 0x21: case 0x22: case 0x23: case 0x25: case 0x26: case 0x27:
                System.arraycopy(src, from, dest, to, 11);
                break;
            default: dest[to] = 5;
        }
    }
}
