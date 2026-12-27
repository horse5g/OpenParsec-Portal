package com.example.parsecdemo;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;

public class PortalDiscoveryTest {
    @Test public void answersOnlyMatchingModeAndEchoesNonce() {
        byte[] query="OPP10123456789ABCDEF".getBytes(StandardCharsets.US_ASCII);
        assertFalse(PortalDiscovery.answer(query,19,true));
        assertFalse(PortalDiscovery.answer(query,20,false));
        assertTrue(PortalDiscovery.answer(query,20,true));
        assertEquals("OPR10123456789ABCDEF",new String(query,StandardCharsets.US_ASCII));
        assertFalse(PortalDiscovery.answer(query,20,true));
        query[2]='Q';
        assertTrue(PortalDiscovery.answer(query,20,false));
    }
    @Test public void privateWifiOnly() throws Exception {
        InetAddress local=InetAddress.getByName("192.168.1.4");
        InetAddress peer=InetAddress.getByName("192.168.0.10");
        assertTrue(PortalDiscovery.neighbor(local,peer,23));
        assertFalse(PortalDiscovery.neighbor(local,peer,24));
        assertFalse(PortalDiscovery.neighbor(local,local,24));
        assertFalse(PortalDiscovery.neighbor(local,InetAddress.getByName("8.8.8.8"),0));
        assertFalse(PortalDiscovery.neighbor(local,InetAddress.getByName("::1"),24));
    }
}
