package com.example.parsecdemo;

import org.junit.Test;
import static org.junit.Assert.*;

public class WakeTest {
    @Test public void format() {
        byte[] packet=HostExtras.packet("020AFC001122");
        assertEquals(102,packet.length);
        for(int i=0;i<6;i++)assertEquals(-1,packet[i]);
        int[] expected={2,10,252,0,17,34};
        for(int i=6;i<102;i++)assertEquals(expected[i%6],packet[i]&255);
    }
    @Test public void rejectInvalidAddresses() {
        for(String s:new String[]{"FFFFFFFFFFFF","010000000000","000000000000","1020","10XX00000000"})
            assertFalse(HostExtras.valid(s));
    }
    @Test public void staleCatalogIsInert() {
        HostExtras link=new HostExtras();
        HostExtras.Catalog games=new HostExtras.Catalog(311,new String[]{"Game"},null);
        link.catalog=games;
        assertFalse(link.request(games,1));
        assertTrue(link.request(games,0));
        assertFalse(link.request(games,0));
        byte[] packet=link.take();
        assertEquals(64,packet.length);
        assertEquals(311,java.nio.ByteBuffer.wrap(packet).getInt(4));
        link.clear();
        assertFalse(link.request(games,0));
        assertNull(link.take());
    }
}
