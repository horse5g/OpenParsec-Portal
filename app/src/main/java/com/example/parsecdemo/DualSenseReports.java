package com.example.parsecdemo;

/** Only adaptive triggers cross the return channel. No arbitrary HID writes. */
final class DualSenseReports {
    static final int INPUT = 64, OUTPUT = 23;
    static byte[] off() {
        byte[] report = new byte[48];
        report[0] = 2;
        report[1] = 12;
        report[11] = report[22] = 5;
        return report;
    }

    static byte[] triggers(byte[] frame) {
        if (frame.length != OUTPUT || (frame[0] & ~12) != 0 || frame[0] == 0) return null;
        byte[] report = new byte[48];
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
