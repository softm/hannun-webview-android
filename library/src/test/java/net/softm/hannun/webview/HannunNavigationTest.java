package net.softm.hannun.webview;

import org.junit.Test;
import static org.junit.Assert.*;
import static net.softm.hannun.webview.HannunNavigation.Target.*;

public class HannunNavigationTest {
    private final HannunNavigation nav = new HannunNavigation("https://example.org/");


    @Test public void schemeAndAuthorityBoundaries() {
        assertTrue(nav.trusted("https://example.org:443/path?q=1"));
        assertFalse(nav.trusted("https://example.org:444/path"));
        for (String url : new String[]{"http://example.org","file:///test","javascript:alert(1)",
             "intent://foo","https://someone@example.org","data:text/html,hello","nmap:bad"})
            assertEquals(url,BLOCK,nav.route(url,true));
        assertEquals(EXTERNAL, nav.route("tmap://route?goalx=127&goaly=37",true));
        assertEquals(BLOCK, nav.route("tmap://route",false));
    }
    @Test public void providerAndCoordinateBoundaries() {
        assertEquals("net.daum.android.map",HannunNavigation.mapPackage("https","map.kakao.com"));
        assertEquals("com.nhn.android.nmap",HannunNavigation.mapPackage("https","map.naver.com"));
        assertEquals("com.skt.tmap",HannunNavigation.mapPackage("tmap","route"));
        assertNull(HannunNavigation.mapPackage("https","map.kakao.com.example.org"));
        assertTrue(HannunNavigation.coordinates("37.5","126.5"));
        assertFalse(HannunNavigation.coordinates("91","127"));
        assertFalse(HannunNavigation.coordinates("37","127&x"));
    }
}
