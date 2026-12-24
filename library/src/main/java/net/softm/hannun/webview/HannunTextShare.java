package net.softm.hannun.webview;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.webkit.WebView;
import android.widget.Toast;
import androidx.activity.ComponentActivity;
import androidx.webkit.WebMessageCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import org.json.JSONArray;
import org.json.JSONObject;
import java.net.URI;
import java.net.URLDecoder;
import java.util.Collections;

/** Opt-in share chooser for bounded same-origin public collection URLs only. */
public final class HannunTextShare implements AutoCloseable {
    public static final String BRIDGE = "HannunTextShare";
    private final ComponentActivity activity;
    private final String origin, path, site;
    private WebView view;
    private boolean closed;
    public HannunTextShare(ComponentActivity activity, String mapUrl, String site) {
        this.activity = activity;
        Uri uri = Uri.parse(mapUrl);
        this.origin = originOf(uri);
        this.path = uri.getPath() == null || uri.getPath().isEmpty() ? "/" : uri.getPath();
        if (origin.isEmpty() || site == null || !site.matches("[a-z0-9_-]{1,64}")) throw new IllegalArgumentException("Exact HTTPS source and site required");
        this.site = site;
    }
    private static String originOf(Uri uri) {
        if (uri == null || !"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) return "";
        int port = uri.getPort();
        return "https://" + uri.getHost() + (port == -1 || port == 443 ? "" : ":"+port);
    }
    static boolean allowedLink(String url, String origin, String path) {
        if (url == null || url.length() > 24000) return false;
        try {
            URI u = new URI(url);
            if (!"https".equals(u.getScheme()) || u.getHost()==null || u.getRawUserInfo()!=null || u.getRawFragment()!=null) return false;
            int port=u.getPort();String actual="https://"+u.getHost()+(port==-1||port==443?"":":"+port);
            String p=u.getPath().isEmpty()?"/":u.getPath();
            if (!origin.equals(actual) || !(path.equals(p)||("/".equals(path)&&"/index.html".equals(p)))) return false;
            String query=u.getRawQuery();
            return query!=null&&query.startsWith("hns=")&&query.length()>4&&!query.contains("&");
        } catch(Exception e){return false;}
    }
    public boolean attach(WebView web) {
        if(closed||view!=null||!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))return false;
        view=web;
        WebViewCompat.addWebMessageListener(web,BRIDGE,Collections.singleton(origin),(source,message,sourceOrigin,mainFrame,proxy)->{
            if(closed||!mainFrame||!origin.equals(originOf(sourceOrigin))||!origin.equals(originOf(Uri.parse(source.getUrl()==null?"":source.getUrl())))||message.getType()!=WebMessageCompat.TYPE_STRING)return;
            try{
                String raw=message.getData();
                if(raw==null||raw.length()>26000)throw new IllegalArgumentException();
                JSONObject data=new JSONObject(raw);
                String url=data.getString("url");
                if(!allowedLink(url,origin,path))throw new IllegalArgumentException();
                String q=new URI(url).getRawQuery();
                JSONObject collection=new JSONObject(URLDecoder.decode(q.substring(4),"UTF-8"));
                if(collection.length()!=4||collection.getInt("v")!=1||!site.equals(collection.getString("site")))throw new IllegalArgumentException();
                String kind=collection.getString("kind");
                if(!kind.equals("favorites")&&!kind.equals("comparison"))throw new IllegalArgumentException();
                JSONArray ids=collection.getJSONArray("ids");
                if(ids.length()<1||ids.length()>500)throw new IllegalArgumentException();
                for(int i=0;i<ids.length();i++){Object value=ids.get(i);if(!(value instanceof String)||!((String)value).matches("[\\p{L}\\p{N}:._-]{1,160}"))throw new IllegalArgumentException();}
                if(activity.isFinishing()||activity.isDestroyed())return;
                Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain");
                send.putExtra(Intent.EXTRA_TEXT,url);
                send.putExtra(Intent.EXTRA_SUBJECT,(kind.equals("comparison")?"비교함":"즐겨찾기")+" "+ids.length()+"곳");
                // Chooser only; the user selects KakaoTalk or another installed app and sends.
                activity.startActivity(Intent.createChooser(send,"공유할 앱 선택"));
            }catch(ActivityNotFoundException e){toast("공유할 앱이 없습니다. 링크 복사를 이용해 주세요.");}
            catch(Exception e){toast("공유 링크를 확인해 주세요.");}
        });
        return true;
    }
    private void toast(String message){Toast.makeText(activity,message,Toast.LENGTH_SHORT).show();}
    @Override public void close(){closed=true;if(view!=null&&WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))WebViewCompat.removeWebMessageListener(view,BRIDGE);view=null;}
}
