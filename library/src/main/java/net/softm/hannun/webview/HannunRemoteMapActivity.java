package net.softm.hannun.webview;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.webkit.GeolocationPermissions;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.Toast;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.graphics.Insets;
import java.util.Map;

/** Opt-in HTTPS map host. Existing offline HannunWebViewActivity is unchanged. */
public abstract class HannunRemoteMapActivity extends ComponentActivity {
    private WebView web;
    private HannunReportShare reportShare;
    private HannunTextShare textShare;
    private String origin;
    private GeolocationPermissions.Callback geoCallback;
    private String geoOrigin;
    private ActivityResultLauncher<String[]> geoPermission;
    protected abstract String mapUrl();
    /** Explicit opt-in for public collection links; existing hosts are unchanged. */
    protected String collectionShareSiteId() { return null; }
    protected void onMapWebViewCreated(WebView view, LinearLayout adHost) {}
    protected void onCreateNativeControls(LinearLayout controls) {}
    protected void onExitRequested() {
        new AlertDialog.Builder(this).setMessage("앱을 종료하시겠습니까?")
            .setNegativeButton("취소", null).setPositiveButton("종료", (d,w)->finish()).show();
    }
    private static String httpsOrigin(Uri uri) {
        if (uri == null || !"https".equals(uri.getScheme()) || uri.getHost() == null
                || uri.getUserInfo() != null) return "";
        int port = uri.getPort();
        return "https://" + uri.getHost() + (port == -1 || port == 443 ? "" : ":" + port);
    }
    private boolean trusted(String url) {
        return url != null && origin.equals(httpsOrigin(Uri.parse(url)));
    }
    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }
    private void finishGeo(boolean allowed) {
        GeolocationPermissions.Callback cb = geoCallback;
        String requested = geoOrigin;
        geoCallback = null; geoOrigin = null;
        if (cb != null) cb.invoke(requested, allowed && web != null && trusted(web.getUrl()), false);
    }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        origin = httpsOrigin(Uri.parse(mapUrl()));
        if (origin.isEmpty()) throw new IllegalArgumentException("HTTPS map URL required");
        reportShare = new HannunReportShare(this, origin);
        geoPermission = registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),
            (Map<String,Boolean> grants) -> finishGeo(hasLocationPermission()));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                 | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            v.setPadding(safe.left,safe.top,safe.right,safe.bottom);
            return insets;
        });
        web = new WebView(this);
        root.addView(web, new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(controls, new LinearLayout.LayoutParams(-1,-2));
        LinearLayout adHost = new LinearLayout(this);
        adHost.setOrientation(LinearLayout.VERTICAL);
        root.addView(adHost, new LinearLayout.LayoutParams(-1,-2));
        setContentView(root);
        ViewCompat.requestApplyInsets(root);

        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setGeolocationEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        if (android.os.Build.VERSION.SDK_INT >= 26) settings.setSafeBrowsingEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (!request.isForMainFrame()) return false;
                Uri target = request.getUrl();
                if (trusted(target.toString())) return false;
                if ("https".equals(target.getScheme()) && target.getHost() != null && target.getUserInfo() == null) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW,target)); }
                    catch (ActivityNotFoundException e) { toast("링크를 열 수 없습니다."); }
                } else if ("tel".equals(target.getScheme())) {
                    try { startActivity(new Intent(Intent.ACTION_DIAL,target)); }
                    catch (ActivityNotFoundException e) { toast("전화 앱을 열 수 없습니다."); }
                }
                return true;
            }
            @Override public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                handler.cancel();
            }
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
                if (!trusted(url)) { view.stopLoading(); return; }
                finishGeo(false);
                super.onPageStarted(view,url,icon);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onGeolocationPermissionsShowPrompt(String requested, GeolocationPermissions.Callback callback) {
                if (!origin.equals(httpsOrigin(Uri.parse(requested))) || !trusted(web.getUrl())) {
                    callback.invoke(requested,false,false); return;
                }
                if (hasLocationPermission()) { callback.invoke(requested,true,false); return; }
                if (geoCallback != null) { callback.invoke(requested,false,false); return; }
                geoCallback = callback; geoOrigin = requested;
                geoPermission.launch(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION});
            }
            @Override public void onGeolocationPermissionsHidePrompt() { finishGeo(false); }
        });
        boolean nativeReports = reportShare.attach(web);
        if (collectionShareSiteId() != null) {
            textShare = new HannunTextShare(this, mapUrl(), collectionShareSiteId());
            textShare.attach(web);
        }
        web.setDownloadListener((url, ua, disposition, mime, length) -> {
            if (!nativeReports || (url != null && url.startsWith("blob:"))) {
                toast("PDF 저장을 위해 Android System WebView를 업데이트해 주세요.");
            } else if (url != null && !httpsOrigin(Uri.parse(url)).isEmpty()) {
                try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url))); }
                catch (ActivityNotFoundException e) { toast("다운로드 링크를 열 수 없습니다."); }
            }
        });
        onMapWebViewCreated(web,adHost);
        onCreateNativeControls(controls);
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (web.canGoBack()) web.goBack(); else onExitRequested();
            }
        });
        if (state == null || web.restoreState(state) == null) web.loadUrl(mapUrl());
    }
    protected final void toast(String message) { Toast.makeText(this,message,Toast.LENGTH_SHORT).show(); }
    @Override protected void onSaveInstanceState(Bundle state) {
        if (web != null) web.saveState(state);
        super.onSaveInstanceState(state);
    }
    @Override protected void onResume() { super.onResume(); if (web != null) web.onResume(); }
    @Override protected void onPause() { if (web != null) web.onPause(); super.onPause(); }
    @Override protected void onDestroy() {
        finishGeo(false);
        if (reportShare != null) reportShare.close();
        if (textShare != null) textShare.close();
        if (web != null) {
            web.stopLoading();
            if (web.getParent() instanceof android.view.ViewGroup)
                ((android.view.ViewGroup)web.getParent()).removeView(web);
            web.destroy(); web=null;
        }
        super.onDestroy();
    }
}
