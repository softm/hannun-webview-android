package net.softm.hannun.webview;

import java.net.URI;
import java.util.Locale;

/** Pure routing policy. Only the configured HTTPS service may own the map. */
public final class HannunNavigation {
    public enum Target { WEBVIEW, EXTERNAL, BLOCK }
    private final URI home;
    public HannunNavigation(String url) {
        home = URI.create(url);
        if (!trusted(url)) throw new IllegalArgumentException("Invalid HTTPS service");
    }
    public boolean trusted(String url) {
        if (url == null) return false;
        try {
            URI u = URI.create(url);
            return "https".equalsIgnoreCase(u.getScheme()) && u.getHost() != null
                    && u.getRawUserInfo() == null && u.getHost().equalsIgnoreCase(home.getHost())
                    && port(u) == port(home);
        } catch (IllegalArgumentException ignored) { return false; }
    }
    private static int port(URI u) { return u.getPort() == -1 ? 443 : u.getPort(); }

    public Target route(String url, boolean mainFrame) {
        if (url == null) return Target.BLOCK;
        try {
            URI u = URI.create(url);
            String scheme = u.getScheme();
            if (scheme == null || u.getRawUserInfo() != null) return Target.BLOCK;
            if ("https".equalsIgnoreCase(scheme) && u.getHost() != null)
                return !mainFrame || trusted(url) ? Target.WEBVIEW : Target.EXTERNAL;
            if (mainFrame) switch (scheme.toLowerCase(Locale.ROOT)) {
                case "tel": case "sms": case "mailto": case "geo": case "market":
                    return Target.EXTERNAL;
                case "kakaomap": case "nmap": case "tmap":
                    if (u.getHost() != null) return Target.EXTERNAL;
            }
        } catch (IllegalArgumentException ignored) {}
        return Target.BLOCK;
    }

    static String mapPackage(String scheme, String host) {
        switch (scheme.toLowerCase(Locale.ROOT)) {
            case "kakaomap": return "net.daum.android.map";
            case "nmap": return "com.nhn.android.nmap";
            case "tmap": return "com.skt.tmap";
            case "https":
                if ("map.kakao.com".equalsIgnoreCase(host) || "m.map.kakao.com".equalsIgnoreCase(host))
                    return "net.daum.android.map";
                if ("map.naver.com".equalsIgnoreCase(host) || "m.map.naver.com".equalsIgnoreCase(host))
                    return "com.nhn.android.nmap";
        }
        return null;
    }

    static boolean coordinates(String lat, String lon) {
        if (lat == null || lon == null || !lat.matches("-?[0-9]{1,3}(\\.[0-9]+)?")
                || !lon.matches("-?[0-9]{1,3}(\\.[0-9]+)?")) return false;
        return Math.abs(Double.parseDouble(lat)) <= 90 && Math.abs(Double.parseDouble(lon)) <= 180;
    }
}
