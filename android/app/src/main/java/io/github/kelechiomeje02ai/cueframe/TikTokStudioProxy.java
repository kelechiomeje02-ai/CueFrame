package io.github.kelechiomeje02ai.cueframe;

import android.net.Uri;
import android.util.Log;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * TikTok Studio's uploader needs SharedArrayBuffer. Android WebView's cross-origin isolation
 * allowlist only enables that for responses carrying Document-Isolation-Policy, which TikTok does
 * not send. For TikTok Studio document navigations only, fetch the page with the WebView's own
 * cookies and add the header before handing the response back to WebView.
 */
public final class TikTokStudioProxy {
    private static final String TAG = "CueFrame";
    public static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private TikTokStudioProxy() {}

    public static boolean isStudioDocument(WebResourceRequest request) {
        if (request == null || !request.isForMainFrame()) return false;
        if (!"GET".equalsIgnoreCase(request.getMethod())) return false;
        Uri uri = request.getUrl();
        if (uri == null || !"https".equals(uri.getScheme())) return false;
        if (!"www.tiktok.com".equals(uri.getHost())) return false;
        String path = uri.getPath();
        // Only the upload editor needs SharedArrayBuffer. Other Studio pages load normally.
        return path != null && path.startsWith("/tiktokstudio/upload");
    }

    /** Fetch with the WebView cookie jar; returns null to let WebView handle the request normally. */
    public static WebResourceResponse fetch(String url) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(30000);
            connection.setReadTimeout(30000);
            connection.setUseCaches(false);
            connection.setRequestProperty("User-Agent", DESKTOP_UA);
            connection.setRequestProperty("Accept",
                    "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
            connection.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty("Upgrade-Insecure-Requests", "1");
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null && !cookie.isEmpty()) connection.setRequestProperty("Cookie", cookie);

            int status = connection.getResponseCode();
            String reason = connection.getResponseMessage();
            String contentType = connection.getContentType();
            String mime = "text/html";
            if (contentType != null) {
                int semicolon = contentType.indexOf(';');
                mime = (semicolon >= 0 ? contentType.substring(0, semicolon) : contentType).trim();
            }

            Map<String, String> headers = new LinkedHashMap<>();
            Map<String, List<String>> raw = connection.getHeaderFields();
            CookieManager cookies = CookieManager.getInstance();
            if (raw != null) {
                for (Map.Entry<String, List<String>> entry : raw.entrySet()) {
                    if (entry.getKey() == null || entry.getValue() == null || entry.getValue().isEmpty()) {
                        continue;
                    }
                    String name = entry.getKey();
                    String lower = name.toLowerCase();
                    if (lower.equals("set-cookie")) {
                        // The page was fetched outside WebView, so WebView will not see these
                        // headers on its own. Apply every cookie (including rotated session
                        // cookies) to the jar before returning the document.
                        for (String value : entry.getValue()) {
                            if (value != null && !value.isEmpty()) cookies.setCookie(url, value);
                        }
                        continue;
                    }
                    if (lower.equals("content-encoding") || lower.equals("content-length")
                            || lower.equals("transfer-encoding") || lower.equals("connection")) {
                        continue;
                    }
                    headers.put(name, String.join(", ", entry.getValue()));
                }
            }
            headers.put("Document-Isolation-Policy", "isolate-and-require-corp");
            cookies.flush();

            InputStream body = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            if (body == null) body = new ByteArrayInputStream(new byte[0]);
            return new WebResourceResponse(mime, "UTF-8", status,
                    reason == null ? "" : reason, headers, body);
        } catch (Exception error) {
            Log.w(TAG, "Could not add TikTok Studio isolation header", error);
            if (connection != null) connection.disconnect();
            return null;
        }
    }
}
