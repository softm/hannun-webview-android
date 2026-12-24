package net.softm.hannun.webview;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.util.Base64;
import android.webkit.WebView;
import android.widget.Toast;
import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.webkit.JavaScriptReplyProxy;
import androidx.webkit.WebMessageCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import org.json.JSONObject;
import java.io.OutputStream;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Opt-in file export for an exact trusted HTTPS origin. Register before STARTED. */
public final class HannunReportShare implements AutoCloseable {
    public static final String BRIDGE = "HannunReportNative";
    private static final int MAX_PDF = 10 * 1024 * 1024;
    private static final int MAX_MESSAGE = ((MAX_PDF + 2) / 3) * 4 + 4096;
    private final ComponentActivity activity;
    private final String origin;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ActivityResultLauncher<String> createDocument;
    private WebView view;
    private byte[] pending;
    private JavaScriptReplyProxy reply;
    private boolean busy, closed;

    public HannunReportShare(ComponentActivity activity, String trustedHttpsOrigin) {
        this.activity = activity;
        Uri uri = Uri.parse(trustedHttpsOrigin);
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null ||
            uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null ||
            (uri.getPath() != null && !uri.getPath().isEmpty()) ||
            !trustedHttpsOrigin.equals(originOf(uri))) {
            throw new IllegalArgumentException("Exact HTTPS origin required");
        }
        this.origin = trustedHttpsOrigin;
        createDocument = activity.registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/pdf"), this::onDocument);
    }
    private static String originOf(Uri u) {
        if (u == null || !"https".equals(u.getScheme()) || u.getHost() == null ||
            u.getUserInfo() != null) return "";
        int port = u.getPort();
        return "https://" + u.getHost() + (port == -1 || port == 443 ? "" : ":" + port);
    }
    private boolean trusted(WebView web) {
        return web != null && web.getUrl() != null && origin.equals(originOf(Uri.parse(web.getUrl())));
    }
    /** Attach to consumer's WebView before loading the page; no change to existing local host. */
    public boolean attach(WebView web) {
        if (closed || view != null || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return false;
        view = web;
        WebViewCompat.addWebMessageListener(web, BRIDGE, Collections.singleton(origin),
            (source, message, sourceOrigin, mainFrame, proxy) -> {
                if (closed || !mainFrame || !origin.equals(originOf(sourceOrigin)) ||
                    !trusted(source) || message.getType() != WebMessageCompat.TYPE_STRING) return;
                receive(message.getData(), proxy);
            });
        return true;
    }
    private void receive(String raw, JavaScriptReplyProxy proxy) {
        if (busy) { respond(proxy,false,"기존 PDF 저장 요청을 완료해 주세요."); return; }
        try {
            if (raw == null || raw.length() > MAX_MESSAGE) throw new IllegalArgumentException();
            JSONObject data = new JSONObject(raw);
            if (!"saveAndSharePdf".equals(data.getString("type"))) throw new IllegalArgumentException();
            String filename = data.getString("name");
            if (filename.length() > 150 || !filename.endsWith(".pdf") ||
                filename.contains("/") || filename.contains("\\") || filename.contains("..") ||
                filename.chars().anyMatch(c -> c < 32 || c == 127)) throw new IllegalArgumentException();
            byte[] bytes = Base64.decode(data.getString("base64"), Base64.NO_WRAP);
            if (bytes.length < 8 || bytes.length > MAX_PDF ||
                bytes[0] != '%' || bytes[1] != 'P' || bytes[2] != 'D' || bytes[3] != 'F' || bytes[4] != '-')
                throw new IllegalArgumentException();
            pending = bytes; reply = proxy; busy = true;
            createDocument.launch(filename);
        } catch (Exception e) {
            pending = null; reply = null; busy = false;
            respond(proxy,false,"PDF 형식이나 크기를 확인해 주세요.");
        }
    }
    private void onDocument(Uri uri) {
        byte[] bytes = pending; JavaScriptReplyProxy proxy = reply;
        pending = null; reply = null;
        if (closed || uri == null || bytes == null || !"content".equals(uri.getScheme())) {
            busy = false; respond(proxy,false,"PDF 저장을 취소했습니다."); return;
        }
        io.execute(() -> {
            boolean ok = false;
            try (OutputStream out = activity.getContentResolver().openOutputStream(uri,"wt")) {
                if (out != null) { out.write(bytes); out.flush(); ok = true; }
            } catch (Exception ignored) {}
            final boolean saved = ok;
            activity.runOnUiThread(() -> {
                busy = false;
                if (closed || activity.isFinishing() || activity.isDestroyed()) return;
                if (!saved) { respond(proxy,false,"PDF 저장 실패"); return; }
                if (!trusted(view)) {
                    Toast.makeText(activity,"PDF 저장 완료",Toast.LENGTH_SHORT).show(); return;
                }
                Intent send = new Intent(Intent.ACTION_SEND).setType("application/pdf")
                    .putExtra(Intent.EXTRA_STREAM,uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                send.setClipData(ClipData.newRawUri("PDF",uri));
                try {
                    activity.startActivity(new Intent(send).setPackage("com.kakao.talk"));
                    respond(proxy,true,"PDF 저장 완료 · 카카오톡 공유 화면을 열었습니다.");
                } catch (ActivityNotFoundException | SecurityException e) {
                    try {
                        activity.startActivity(Intent.createChooser(send,"PDF 공유"));
                        respond(proxy,true,"PDF 저장 완료 · 공유 앱을 선택하세요.");
                    } catch (RuntimeException error) {
                        respond(proxy,true,"PDF는 저장됐습니다. 카카오톡에서 파일을 첨부해 주세요.");
                    }
                }
            });
        });
    }
    private void respond(JavaScriptReplyProxy proxy,boolean ok,String message) {
        if (closed || proxy == null || !trusted(view)) return;
        try { proxy.postMessage(new JSONObject().put("type","reportResult").put("ok",ok).put("message",message).toString()); }
        catch (Exception ignored) {}
    }
    @Override public void close() {
        if (closed) return;
        closed = true; pending = null; reply = null; createDocument.unregister();
        if (view != null && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))
            WebViewCompat.removeWebMessageListener(view, BRIDGE);
        view = null; io.shutdownNow();
    }
}
