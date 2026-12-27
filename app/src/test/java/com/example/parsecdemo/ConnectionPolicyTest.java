package com.example.parsecdemo;

import org.junit.Test;

import static org.junit.Assert.*;

public class ConnectionPolicyTest {
    @Test public void reconnectAllowsThreeAttemptsIncludingTheFirst() {
        ConnectionPolicy policy = new ConnectionPolicy(true);
        assertEquals(2000, policy.nextDelay(-12019, true));
        assertEquals(5000, policy.nextDelay(-6023, true));
        assertEquals(ConnectionPolicy.STOP, policy.nextDelay(-6101, true));
    }

    @Test public void offlineDoesNotSpendOrResetTheBudget() {
        ConnectionPolicy policy = new ConnectionPolicy(true);
        assertEquals(2000, policy.nextDelay(2000, true));
        for (int i = 0; i < 10; ++i) assertEquals(0, policy.nextDelay(-12019, false));
        assertEquals(5000, policy.nextDelay(-12019, true));
        assertEquals(ConnectionPolicy.STOP, policy.nextDelay(-12019, true));
    }

    @Test public void setupGetsOneRetry() {
        ConnectionPolicy initial = new ConnectionPolicy(false);
        assertEquals(1500, initial.nextDelay(-6023, true));
        assertEquals(ConnectionPolicy.STOP, initial.nextDelay(-6023, true));
        ConnectionPolicy reconnect = new ConnectionPolicy(true);
        assertEquals(1500, reconnect.nextDelay(-8000, true));
        assertEquals(ConnectionPolicy.STOP, reconnect.nextDelay(-8000, true));
    }

    @Test public void terminalErrorsAndApprovalNeverTriggerAnotherRequest() {
        for (int code : new int[]{4, 5, 6, 8, 9, -3008, -12018, -13011, -36000}) {
            for (boolean online : new boolean[]{false, true}) {
                assertEquals(ConnectionPolicy.STOP, new ConnectionPolicy(true).nextDelay(code, online));
            }
        }
    }
}
