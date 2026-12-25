package io.github.kelechiomeje02ai.cueframe;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.util.Log;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.Locale;

/**
 * Shows TikTok's own login page inside CueFrame. CueFrame never creates a password field and
 * never receives the password: the page, cookies and sign-in flow all belong to TikTok.
 */
public class LoginActivity extends Activity {
    private static final String TAG = "CueFrameLogin";
    private static final String LOGIN_URL = "https://www.tiktok.com/login";
    private static final String HOME_URL = "https://www.tiktok.com/";

    /**
     * TikTok's login page offers "Use TikTok app" on mobile. Clicking it hands off to the
     * installed TikTok app through TikTok's own sign-in flow (the app then authorises the
     * browser session), so the session that CueFrame needs for Studio still ends up in this
     * WebView. Runs at most once per login screen.
     */
    private static final String APP_AUTH_SCRIPT = """
            (function () {
              if (window.__cueFrameAppAuthClicked) return true;
              var candidates = document.querySelectorAll('button, a, [role="button"], [role="tab"]');
              for (var i = 0; i < candidates.length; i++) {
                var el = candidates[i];
                var label = (el.innerText || el.textContent || '').replace(/\\s+/g, ' ').trim();
                if (!/^use (the )?tiktok app$/i.test(label)) continue;
                if (el.disabled || el.getAttribute('aria-disabled') === 'true') continue;
                var rect = el.getBoundingClientRect();
                if (rect.width <= 0 || rect.height <= 0) continue;
                window.__cueFrameAppAuthClicked = true;
                el.click();
                return true;
              }
              return false;
            })()
            """;

    /** Reads the public profile data TikTok embeds in its signed-in web page. */
    private static final String ACCOUNT_SCRIPT = """
            (function () {
              try {
                var el = document.getElementById('__UNIVERSAL_DATA_FOR_REHYDRATION__');
                if (!el) return '';
                var data = JSON.parse(el.textContent);
                var scope = data.__DEFAULT_SCOPE__ || {};
                var detail = scope['webapp.user-detail'] || {};
                var user = (detail.userInfo && detail.userInfo.user) || {};
                if (!user.uniqueId) {
                  var app = scope['webapp.app-context'] || {};
                  if (app.user) user = app.user;
                }
                if (user && user.uniqueId) {
                  return JSON.stringify({
                    uniqueId: String(user.uniqueId),
                    nickname: String(user.nickname || user.nickName || '')
                  });
                }
                return '';
              } catch (e) {
                return '';
              }
            })()
            """;

    private WebView webView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean finished = false;
    private boolean navigatedHome = false;
    private boolean appAuthAttempted = false;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (finished || webView == null) return;
            if (!appAuthAttempted && TikTokShare.isInstalled(LoginActivity.this)) {
                webView.evaluateJavascript(APP_AUTH_SCRIPT, clicked -> {
                    if ("true".equals(clicked) && !appAuthAttempted) {
                        appAuthAttempted = true;
                        Log.d(TAG, "Handing TikTok sign-in off to the installed TikTok app");
                    }
                });
            }
            webView.evaluateJavascript(ACCOUNT_SCRIPT, value -> {
                if (finished) return;
                String[] account = parseAccount(value);
                if (account != null) {
                    completeLogin(account[0], account[1]);
                    return;
                }
                // If a session cookie exists but the page had no profile data, visit the home
                // page once so TikTok can render the signed-in account there.
                if (!navigatedHome) {
                    String cookies = CookieManager.getInstance().getCookie("https://www.tiktok.com/");
                    if (cookies != null && (cookies.contains("sessionid=") || cookies.contains("sessionid_ss="))) {
                        navigatedHome = true;
                        webView.loadUrl(HOME_URL);
                    }
                }
                handler.postDelayed(poll, 2000);
            });
        }
    };

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private static boolean isTikTokAppScheme(String scheme) {
        if (scheme == null) return false;
        switch (scheme.toLowerCase(Locale.ROOT)) {
            case "snssdk1128":
            case "snssdk1233":
            case "snssdk2329":
            case "tiktok":
            case "aweme":
            case "musical_ly":
            case "intent":
                return true;
            default:
                return false;
        }
    }

    /** Lets TikTok's login page launch the installed app to finish authentication. */
    private boolean openTikTokScheme(Uri uri) {
        try {
            Intent intent;
            if ("intent".equalsIgnoreCase(uri.getScheme())) {
                intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME);
            } else {
                intent = new Intent(Intent.ACTION_VIEW, uri);
            }
            startActivity(intent);
        } catch (Exception error) {
            Log.w(TAG, "Could not hand off TikTok sign-in to the TikTok app", error);
            Toast.makeText(this,
                    "Couldn't open the TikTok app. Use the sign-in options on TikTok's page.",
                    Toast.LENGTH_LONG).show();
        }
        return true;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.parseColor("#0C0D0F"));
        getWindow().setNavigationBarColor(Color.parseColor("#0C0D0F"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0C0D0F"));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.parseColor("#101215"));
        bar.setPadding(dp(16), dp(9), dp(8), dp(9));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView title = new TextView(this);
        title.setText("TikTok sign in");
        title.setTextColor(Color.parseColor("#F4F1EC"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        TextView sub = new TextView(this);
        sub.setText(TikTokShare.isInstalled(this)
                ? "Handing off to your TikTok app · CueFrame never sees your password"
                : "TikTok app not installed · sign in below or open your browser");
        sub.setTextColor(Color.parseColor("#8E8A83"));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        sub.setPadding(0, dp(2), 0, 0);
        copy.addView(title);
        copy.addView(sub);
        bar.addView(copy);

        TextView browser = new TextView(this);
        browser.setText("Browser");
        browser.setTextColor(Color.parseColor("#D8D4CD"));
        browser.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        browser.setTypeface(browser.getTypeface(), android.graphics.Typeface.BOLD);
        browser.setPadding(dp(10), dp(12), dp(10), dp(12));
        browser.setClickable(true);
        browser.setOnClickListener(view -> {
            if (!TikTokBrowser.openLogin(this)) {
                Toast.makeText(this, "Couldn't open the default browser.", Toast.LENGTH_LONG).show();
            }
        });
        bar.addView(browser);

        TextView close = new TextView(this);
        close.setText("Close");
        close.setTextColor(Color.parseColor("#FF9A76"));
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        close.setTypeface(close.getTypeface(), android.graphics.Typeface.BOLD);
        close.setPadding(dp(14), dp(12), dp(10), dp(12));
        close.setClickable(true);
        close.setOnClickListener(view -> finish());
        bar.addView(close);
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        webView = new WebView(this);
        webView.setBackgroundColor(Color.WHITE);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setSupportZoom(false);
        // TikTok's page works with a regular Chrome mobile user agent; the default WebView
        // agent contains a "; wv" marker that some login pages reject.
        settings.setUserAgentString(settings.getUserAgentString().replace("; wv", ""));
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme();
                if ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme)) return false;
                if (isTikTokAppScheme(scheme)) return openTikTokScheme(uri);
                return true;
            }
        });
        root.addView(webView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        WebView.setWebContentsDebuggingEnabled(true);
        webView.loadUrl(LOGIN_URL);
        handler.postDelayed(poll, 1500);
    }

    private String[] parseAccount(String rawValue) {
        if (rawValue == null || rawValue.isEmpty() || "null".equals(rawValue)) return null;
        try {
            Object decoded = new JSONTokener(rawValue).nextValue();
            JSONObject account;
            if (decoded instanceof String) {
                String payload = ((String) decoded).trim();
                if (payload.isEmpty() || "null".equals(payload)) return null;
                account = new JSONObject(payload);
            } else if (decoded instanceof JSONObject) {
                account = (JSONObject) decoded;
            } else {
                return null;
            }
            String handle = account.optString("uniqueId", "").trim();
            if (handle.isEmpty()) return null;
            return new String[]{handle, account.optString("nickname", "")};
        } catch (Exception ignored) {
            Log.d(TAG, "Account data could not be parsed: " + ignored.getClass().getSimpleName());
            return null;
        }
    }

    private void completeLogin(String handle, String nickname) {
        if (finished) return;
        finished = true;
        handler.removeCallbacks(poll);
        new TikTokAccountStore(this).save(handle, nickname);
        CookieManager.getInstance().flush();
        setResult(RESULT_OK);
        Toast.makeText(this, "TikTok account connected.", Toast.LENGTH_SHORT).show();
        finish();
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        finished = true;
        handler.removeCallbacks(poll);
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
