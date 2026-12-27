package com.example.parsecdemo;

/** One foreground connection request. Status values follow sdk/parsec.h. */
final class ConnectionPolicy {
    static final int APPROVAL = 6;
    static final int INTERRUPTED = -12019;
    static final long APPROVAL_TIMEOUT_MS = 60_000;
    static final long STOP = -1;

    private final boolean reconnect;
    private int retries;

    ConnectionPolicy(boolean reconnect) {
        this.reconnect = reconnect;
    }

    static boolean retryable(int status) {
        return switch (status) {
            // Host offline, transient transport, peer negotiation or stale connection.
            case 99, 2000, -1, -3, -4, -14, -6101, -6105,
                 -3001, -3002, -3003, -3005, -3006, -3007, -3009,
                 -6023, -6024, -6033, -6111, -6112, -8000, -9002,
                 -12007, -12008, -12017, INTERRUPTED, -13015 -> true;
            default -> status <= -800000; // Android SOCKET_ERR - errno
        };
    }

    /** Check connectivity before counting a failure. Offline time costs no attempts. */
    long nextDelay(int status, boolean online) {
        if (!retryable(status)) return STOP;
        if (!online) return 0;
        if (!reconnect || status == -8000) return retries++ == 0 ? 1500 : STOP;
        return switch (retries++) {
            case 0 -> 2000;
            case 1 -> 5000;
            default -> STOP;
        };
    }

    static String message(int status) {
        return switch (status) {
            case 4 -> "Host shut down";
            case 5 -> "Removed by host";
            case APPROVAL -> "Host approval timed out";
            case 8 -> "Connection declined";
            case 9 -> "Connection cancelled";
            case -3008 -> "Authentication failed. Sign in again";
            default -> "Connection failed (code " + status + ")";
        };
    }
}
