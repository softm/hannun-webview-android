package net.softm.hannun.webview;
import org.junit.Test;
import static org.junit.Assert.*;
public class HannunTextShareTest {
 @Test public void onlySameOriginCollectionLink() {
   String origin="https://example.org";
   assertTrue(HannunTextShare.allowedLink(origin+"/?hns=%7B%7D",origin,"/"));
   assertTrue(HannunTextShare.allowedLink(origin+"/index.html?hns=%7B%7D",origin,"/"));
   for(String s:new String[]{"https://evil.org/?hns=x",origin+"/?hns=x&token=y",origin+"/?hns=x#hidden",origin+"/other?hns=x","https://user@example.org/?hns=x",origin+"/?token=x",origin+"/?hns="})assertFalse(s,HannunTextShare.allowedLink(s,origin,"/"));
 }
}
