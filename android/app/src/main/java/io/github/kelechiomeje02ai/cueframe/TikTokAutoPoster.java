package io.github.kelechiomeje02ai.cueframe;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Drives TikTok Studio's web uploader in a WebView living inside AutoPostService.
 * The JS asset (www/tiktok_auto.js) performs the DOM work; this class supplies the
 * trusted file, cookies, document-isolation header and the bridge callbacks.
 */
public final class TikTokAutoPoster {
    public interface Listener {
        void onStage(String text);
        void onProgress(int percent);
        void onPostClicked();
        void onFinished(JSONObject result);
    }

    private static final String TAG = "CueFrame";
    private static final String UPLOAD_URL = "https://www.tiktok.com/tiktokstudio/upload";
    private static final String MEDIA_PATH = "/__cueframe_video__";
    private static final long HARD_TIMEOUT_MS = 8 * 60 * 1000L;
    private static final int VIEW_WIDTH = 1080;
    private static final int VIEW_HEIGHT = 2300;

    private final Context context;
    private final Post post;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WebView webView;
    private boolean finished = false;
    private boolean clicked = false;
    private String pendingLoadErrorUrl = null;

    private final Runnable hardTimeout = () -> {
        if (finished) return;
        JSONObject result = new JSONObject();
        try {
            result.put("ok", false);
            result.put("clicked", clicked);
            result.put("error", clicked
                    ? "CueFrame lost track after clicking Post. Check your TikTok profile before trying again."
                    : "TikTok Studio took too long to respond. Nothing was posted; try again.");
        } catch (JSONException ignored) {}
        finish(result);
    };

    public TikTokAutoPoster(Context context, Post post, Listener listener) {
        this.context = context;
        this.post = post;
        this.listener = listener;
    }

    /** Must be called on the main thread. */
    public void start() {
        if (finished || webView != null) return;
        try {
            webView = new WebView(context);
            webView.setBackgroundColor(0xFFFFFFFF);
            WebViewIsolation.allowTikTokStudio(webView);
            WebSettings settings = webView.getSettings();
            settings.setJavaScriptEnabled(true);
            settings.setDomStorageEnabled(true);
            settings.setDatabaseEnabled(true);
            settings.setAllowContentAccess(true);
            settings.setAllowFileAccess(false);
            settings.setSupportMultipleWindows(false);
            settings.setJavaScriptCanOpenWindowsAutomatically(false);
            settings.setMediaPlaybackRequiresUserGesture(true);
            settings.setSupportZoom(false);
            settings.setUserAgentString(TikTokStudioProxy.DESKTOP_UA);
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            CookieManager cookies = CookieManager.getInstance();
            cookies.setAcceptCookie(true);
            cookies.setAcceptThirdPartyCookies(webView, true);

            webView.setWebChromeClient(new WebChromeClient() {
                @Override
                public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                                 FileChooserParams params) {
                    if (finished || post.videoId == null || post.videoId.isEmpty()) return false;
                    Uri video = CueVideoProvider.uriFor(context, post.videoId);
                    callback.onReceiveValue(new Uri[]{video});
                    return true;
                }

                @Override
                public boolean onConsoleMessage(ConsoleMessage message) {
                    if (message.message() != null && message.message().startsWith("CueFrame")) {
                        Log.i(TAG, "TikTok Studio " + message.message());
                    } else if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                        Log.w(TAG, "TikTok WebView console: " + message.message()
                                + " (" + message.sourceId() + ":" + message.lineNumber() + ")");
                    }
                    return true;
                }
            });
            webView.setWebViewClient(new WebViewClient() {
                @Override
                public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                    if ("www.tiktok.com".equals(request.getUrl().getHost())
                            && MEDIA_PATH.equals(request.getUrl().getPath())) {
                        WebResourceResponse media = videoResponse();
                        if (media != null) return media;
                    }
                    if (TikTokStudioProxy.isStudioDocument(request)) {
                        WebResourceResponse response = TikTokStudioProxy.fetch(request.getUrl().toString());
                        if (response != null) return response;
                    }
                    return super.shouldInterceptRequest(view, request);
                }

                @Override
                public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    String scheme = request.getUrl().getScheme();
                    return !("https".equals(scheme) || "http".equals(scheme));
                }

                @Override
                public void onPageFinished(WebView view, String url) {
                    Log.d(TAG, "TikTok Studio page finished: " + url);
                    if (pendingLoadErrorUrl != null) {
                        // WebView reports ERR_FAILED for the intercepted upload URL even when it
                        // completes TikTok's redirect to the login page. That is a signed-out
                        // state, not a network problem. Don't run our script in the transient
                        // error document (it has no document.head); wait for the login page.
                        if (url == null || !url.contains("/login")) return;
                        pendingLoadErrorUrl = null;
                    }
                    injectScript();
                }

                @Override
                public void onReceivedError(WebView view, WebResourceRequest request,
                                            WebResourceError error) {
                    if (!request.isForMainFrame() || finished) return;
                    CharSequence description = error.getDescription();
                    Log.w(TAG, "TikTok Studio load error " + error.getErrorCode() + " "
                            + description + " for " + request.getUrl());
                    if (description != null && description.toString().contains("ERR_ABORTED")) return;
                    pendingLoadErrorUrl = request.getUrl().toString();
                    // Give a redirect (for example to TikTok's login page) time to commit.
                    handler.postDelayed(() -> {
                        if (finished || pendingLoadErrorUrl == null || webView == null) return;
                        String current = webView.getUrl();
                        if (current != null && current.contains("/login")) {
                            pendingLoadErrorUrl = null;
                            injectScript();
                        } else {
                            finishLoadError();
                        }
                    }, 20000);
                }

                @Override
                public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                                WebResourceResponse errorResponse) {
                    if (request.isForMainFrame()) {
                        Log.w(TAG, "TikTok Studio HTTP error " + errorResponse.getStatusCode()
                                + " for " + request.getUrl());
                    }
                }
            });
            webView.addJavascriptInterface(new Bridge(), "CuePostBridge");
            if ((context.getApplicationInfo().flags
                    & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                WebView.setWebContentsDebuggingEnabled(true);
            }
            // A service WebView has no Activity window; give it a phone-sized layout explicitly
            // so TikTok Studio's DOM renders while the service posts in the background.
            int widthSpec = View.MeasureSpec.makeMeasureSpec(VIEW_WIDTH, View.MeasureSpec.EXACTLY);
            int heightSpec = View.MeasureSpec.makeMeasureSpec(VIEW_HEIGHT, View.MeasureSpec.EXACTLY);
            webView.measure(widthSpec, heightSpec);
            webView.layout(0, 0, VIEW_WIDTH, VIEW_HEIGHT);
            handler.postDelayed(hardTimeout, HARD_TIMEOUT_MS);
            listener.onStage("Opening TikTok Studio…");
            webView.loadUrl(UPLOAD_URL);
        } catch (Exception error) {
            Log.w(TAG, "Could not create the TikTok Studio WebView", error);
            JSONObject result = new JSONObject();
            try {
                result.put("ok", false);
                result.put("clicked", false);
                result.put("error", "Could not start the TikTok uploader on this phone. Try again.");
            } catch (JSONException ignored) {}
            finish(result);
        }
    }

    private String readScript() {
        StringBuilder out = new StringBuilder();
        try (InputStream input = context.getAssets().open("www/tiktok_auto.js");
             BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) out.append(line).append('\n');
        } catch (Exception error) {
            Log.w(TAG, "Could not read the TikTok automation script", error);
            return "";
        }
        return out.toString();
    }

    /**
     * Serve the app-private video to the TikTok Studio page on a same-origin URL. The page's
     * automation script fetches it into a File and hands that File to TikTok's file input.
     * Android WebView never invokes onShowFileChooser for a script-triggered click, so a
     * background post must not depend on opening the system file picker.
     */
    private WebResourceResponse videoResponse() {
        if (post.videoId == null || post.videoId.isEmpty()) return null;
        File file = new File(new PostStore(context).videosDir(), post.videoId);
        if (!file.isFile()) return null;
        String mime = post.mime;
        if (mime == null || !mime.startsWith("video/")) mime = "video/mp4";
        try {
            Map<String, String> headers = new HashMap<>();
            headers.put("Content-Length", String.valueOf(file.length()));
            headers.put("Cache-Control", "no-store");
            headers.put("Access-Control-Allow-Origin", "https://www.tiktok.com");
            return new WebResourceResponse(mime, null, 200, "OK", headers,
                    new FileInputStream(file));
        } catch (Exception error) {
            Log.w(TAG, "Could not serve the saved video to TikTok Studio", error);
            return null;
        }
    }

    /** Called from onPageFinished. The JS guard makes repeat injection on the same page harmless. */
    private void injectScript() {
        if (finished || webView == null) return;
        String script = readScript();
        if (script.isEmpty()) {
            JSONObject result = new JSONObject();
            try {
                result.put("ok", false);
                result.put("clicked", false);
                result.put("error", "CueFrame's TikTok uploader is missing from this install.");
            } catch (JSONException ignored) {}
            finish(result);
            return;
        }
        try {
            JSONObject job = new JSONObject();
            job.put("caption", post.caption == null ? "" : post.caption);
            job.put("privacy", post.privacy == null ? "everyone" : post.privacy);
            job.put("videoName", post.videoName == null ? "" : post.videoName);
            job.put("mime", post.mime == null ? "" : post.mime);
            webView.evaluateJavascript("window.__cueFrameJob = " + job + ";\n" + script, null);
        } catch (JSONException error) {
            Log.w(TAG, "Could not pass the job to TikTok Studio", error);
        }
    }

    private void finish(JSONObject result) {
        if (finished) return;
        finished = true;
        handler.removeCallbacks(hardTimeout);
        try {
            listener.onFinished(result);
        } catch (Exception error) {
            Log.w(TAG, "Auto poster listener failed", error);
        }
        disposeWebView();
    }

    private void finishLoadError() {
        if (finished) return;
        JSONObject result = new JSONObject();
        try {
            result.put("ok", false);
            result.put("clicked", clicked);
            result.put("error", clicked
                    ? "CueFrame lost the TikTok Studio connection after clicking Post. Check your TikTok profile before trying again."
                    : "Couldn't reach TikTok Studio. Check your internet connection and try again.");
        } catch (JSONException ignored) {}
        finish(result);
    }

    private void disposeWebView() {
        if (webView == null) return;
        final WebView view = webView;
        webView = null;
        try {
            view.stopLoading();
            view.destroy();
        } catch (Exception ignored) {}
    }

    /** Service is being torn down; don't call back into it. */
    public void destroy() {
        finished = true;
        handler.removeCallbacks(hardTimeout);
        disposeWebView();
    }

    private class Bridge {
        @JavascriptInterface
        public void stage(String text) {
            handler.post(() -> {
                if (!finished && text != null) listener.onStage(text);
            });
        }

        @JavascriptInterface
        public void clicked() {
            handler.post(() -> {
                if (finished) return;
                clicked = true;
                listener.onPostClicked();
            });
        }

        @JavascriptInterface
        public void progress(float percent) {
            handler.post(() -> {
                if (finished || Float.isNaN(percent)) return;
                int value = Math.max(0, Math.min(100, Math.round(percent)));
                listener.onProgress(value);
            });
        }

        @JavascriptInterface
        public void done(String json) {
            handler.post(() -> {
                if (finished) return;
                JSONObject result;
                try {
                    result = new JSONObject(json);
                } catch (Exception error) {
                    result = new JSONObject();
                    try {
                        result.put("ok", false);
                        result.put("error", "TikTok posting ended unexpectedly. Check your TikTok profile before trying again.");
                    } catch (JSONException ignored) {}
                }
                try {
                    result.put("clicked", clicked || result.optBoolean("clicked", false));
                } catch (JSONException ignored) {}
                finish(result);
            });
        }
    }
}
