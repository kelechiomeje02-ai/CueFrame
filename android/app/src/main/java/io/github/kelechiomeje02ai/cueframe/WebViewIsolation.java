package io.github.kelechiomeje02ai.cueframe;

import android.util.Log;
import android.webkit.WebView;

import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.util.Collections;
import java.util.Set;

/**
 * Android WebView does not enable cross-origin isolation from COOP/COEP headers alone.
 * TikTok Studio's uploader needs SharedArrayBuffer, so explicitly allowlist only TikTok's
 * trusted HTTPS origin in WebView's profile.
 */
public final class WebViewIsolation {
    private static final String TAG = "CueFrame";
    private static final Set<String> TIKTOK_ORIGINS =
            Collections.singleton("https://www.tiktok.com");

    private WebViewIsolation() {}

    public static void allowTikTokStudio(WebView webView) {
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.CROSS_ORIGIN_ISOLATED_ALLOWLIST)) {
                WebViewCompat.getProfile(webView).setCrossOriginIsolatedAllowlist(TIKTOK_ORIGINS);
            } else {
                Log.w(TAG, "This System WebView cannot enable TikTok cross-origin isolation");
            }
        } catch (Exception error) {
            Log.w(TAG, "Could not allowlist TikTok for cross-origin isolation", error);
        }
    }
}
