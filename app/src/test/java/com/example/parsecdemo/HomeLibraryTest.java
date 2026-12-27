package com.example.parsecdemo;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class HomeLibraryTest {
    @Test public void pinsShortcutsThenRecencyThenAlphabet() {
        HomeLibrary.Entry a=new HomeLibrary.Entry("one","Apple","Steam","");
        HomeLibrary.Entry b=new HomeLibrary.Entry("two","Banana","PC","");
        HomeLibrary.Entry c=new HomeLibrary.Entry("three","Cherry","Epic","");
        HomeLibrary.Shelf shelf=new HomeLibrary.Shelf("pc",true,Arrays.asList(b,c,a));
        var sorted=shelf.sorted(Arrays.asList("gone","three"));
        assertEquals(HomeLibrary.DESKTOP,sorted.get(0).key);
        assertEquals(HomeLibrary.BIG,sorted.get(1).key);
        assertEquals(Arrays.asList(c,a,b),sorted.subList(2,5));
        assertEquals(1,new HomeLibrary.Shelf("pc",false,Collections.emptyList()).sorted(Collections.emptyList()).size());
    }
    @Test public void selectByIdentityAfterReorderAndRejectRevokedGames() {
        HostExtras link=new HostExtras();
        HostExtras.Catalog old=new HostExtras.Catalog(12,new String[]{"Same","Same"},null,new String[]{"one","two"},true);
        HostExtras.Catalog live=new HostExtras.Catalog(13,new String[]{"Same","Same"},null,new String[]{"two","one"},false);
        link.catalog=live;
        assertFalse(link.request(old,0));
        assertFalse(link.request(live,live.find("removed")));
        assertFalse(link.request(live,live.find(HomeLibrary.BIG)));
        assertTrue(link.request(live,live.find("one")));
        assertEquals(1,link.take()[8]);
        link.catalog=old;
        assertTrue(link.request(old,old.find(HomeLibrary.BIG)));
        assertEquals(64,link.take()[8]);
    }
}
