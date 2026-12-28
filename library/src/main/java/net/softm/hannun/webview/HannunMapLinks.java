package net.softm.hannun.webview;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Message;
import android.webkit.*;
import android.widget.Toast;
import java.util.HashSet;
import java.util.Locale;

/** One instance per remote map Activity. Does not replace its clients or JS bridges. */
public final class HannunMapLinks implements AutoCloseable {
    private static final String KEY = "hannun.internal.history.v1";
    private final HannunNavigation policy;
    private final HashSet<WebView> pending = new HashSet<>();

    public HannunMapLinks(String home) { policy = new HannunNavigation(home); }
    public boolean trusted(String url) { return policy.trusted(url); }

    public boolean override(WebView view, WebResourceRequest request) {
        String url = request.getUrl().toString();
        switch (policy.route(url, request.isForMainFrame())) {
            case WEBVIEW: return false;
            case EXTERNAL:
                if (trusted(view.getUrl())) open((Activity)view.getContext(), request.getUrl());
                break;
            default: break;
        }
        return true;
    }

    /** Consume only the first main-frame destination. Never install a bridge on this window. */
    public boolean popup(WebView parent, boolean gesture, Message result) {
        if (!gesture || !trusted(parent.getUrl()) || !pending.isEmpty()
                || !(result.obj instanceof WebView.WebViewTransport)) return false;
        WebView child = new WebView(parent.getContext());
        pending.add(child);
        child.getSettings().setBlockNetworkLoads(true);
        child.getSettings().setAllowFileAccess(false);
        child.getSettings().setAllowContentAccess(false);
        child.setWebViewClient(new WebViewClient() {
            private void consume(String url) {
                if ("about:blank".equals(url) || !pending.remove(child)) return;
                child.stopLoading();
                parent.post(child::destroy);
                if (trusted(parent.getUrl()) && policy.route(url, true) != HannunNavigation.Target.BLOCK)
                    open((Activity)parent.getContext(), Uri.parse(url));
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (r.isForMainFrame()) consume(r.getUrl().toString());
                return true;
            }
            @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap icon) {
                consume(url);
            }
        });
        ((WebView.WebViewTransport)result.obj).setWebView(child);
        result.sendToTarget();
        parent.postDelayed(() -> { if (pending.remove(child)) child.destroy(); }, 5000);
        return true;
    }

    private static boolean launch(Activity a, Uri uri, String pkg) {
        Intent intent = new Intent("tel".equalsIgnoreCase(uri.getScheme()) ?
                Intent.ACTION_DIAL : Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (pkg != null) intent.setPackage(pkg);
        if ("https".equalsIgnoreCase(uri.getScheme())) intent.addCategory(Intent.CATEGORY_BROWSABLE);
        try { a.startActivity(intent); return true; }
        catch (ActivityNotFoundException | SecurityException ignored) { return false; }
    }

    private static Uri appLink(Uri u, String caller) {
        if (!"https".equalsIgnoreCase(u.getScheme())) return u;
        String path = u.getEncodedPath();
        if ("map.kakao.com".equalsIgnoreCase(u.getHost()) && path.startsWith("/link/to/")) {
            String[] parts = path.split(",");
            int n = parts.length;
            if (n >= 3 && HannunNavigation.coordinates(parts[n-2], parts[n-1]))
                return Uri.parse("kakaomap://route?by=CAR&ep=" + parts[n-2] + "," + parts[n-1]);
        }
        if ("map.naver.com".equalsIgnoreCase(u.getHost()) && path.startsWith("/p/search/"))
            return Uri.parse("nmap://search").buildUpon().appendQueryParameter("query",u.getLastPathSegment())
                    .appendQueryParameter("appname",caller).build();
        return u;
    }

    private static Uri fallback(Uri uri) {
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        if ("https".equals(scheme)) return uri;
        String lat = uri.getQueryParameter("dlat"), lon = uri.getQueryParameter("dlng");
        String name = uri.getQueryParameter("dname");
        if ("kakaomap".equals(scheme)) {
            String ep = uri.getQueryParameter("ep");
            if (ep != null && ep.split(",").length == 2) {
                String[] pair = ep.split(",");
                if (HannunNavigation.coordinates(pair[0],pair[1]))
                    return Uri.parse("https://map.kakao.com/link/to/목적지," + pair[0] + "," + pair[1]);
            }
            String q = uri.getQueryParameter("q");
            return Uri.parse("https://map.kakao.com/" + (q == null ? "" : "link/search/" + Uri.encode(q)));
        }
        if ("tmap".equals(scheme)) {
            lat = uri.getQueryParameter("goaly");
            lon = uri.getQueryParameter("goalx");
            name = uri.getQueryParameter("goalname");
        }
        if (HannunNavigation.coordinates(lat,lon))
            return Uri.parse("https://map.kakao.com/link/to/" + Uri.encode(name == null ? "목적지" : name)
                    + "," + lat + "," + lon);
        String query = uri.getQueryParameter("query");
        if (query == null) query = name;
        return Uri.parse("https://map.naver.com/" + (query == null ? "" : "p/search/" + Uri.encode(query)));
    }

    private static void open(Activity activity, Uri u) {
        String pkg = HannunNavigation.mapPackage(u.getScheme(), u.getHost());
        if (pkg != null && launch(activity,appLink(u,activity.getPackageName()),pkg)) return;
        if (!launch(activity,pkg == null ? u : fallback(u),null))
            Toast.makeText(activity,"링크를 열 수 없습니다. 연결 앱을 확인해 주세요.",Toast.LENGTH_SHORT).show();
    }

    private boolean safe(WebBackForwardList list) {
        if (list == null || list.getCurrentItem() == null) return false;
        for (int i=0;i<list.getSize();i++) {
            WebHistoryItem item = list.getItemAtIndex(i);
            if (item == null || !trusted(item.getUrl()) || !trusted(item.getOriginalUrl())) return false;
        }
        return true;
    }
    public void save(WebView view, Bundle state) {
        Bundle history = new Bundle();
        if (trusted(view.getUrl()) && safe(view.saveState(history))) {
            history.putString("page",view.getUrl());
            state.putBundle(KEY,history);
        }
    }
    public boolean restore(WebView view, Bundle state) {
        Bundle history = state == null ? null : state.getBundle(KEY);
        if (history == null || !trusted(history.getString("page"))) return false;
        if (safe(view.restoreState(history))) return true;
        view.stopLoading();
        view.clearHistory();
        return false;
    }
    @Override public void close() {
        for (WebView child : pending) child.destroy();
        pending.clear();
    }
}
