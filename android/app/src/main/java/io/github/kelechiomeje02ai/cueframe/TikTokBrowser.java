package io.github.kelechiomeje02ai.cueframe;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;

/**
 * Opens TikTok's login page in the phone's default browser. This is a convenience for people
 * who want to sign in to TikTok on the web; browsers keep their own cookie jar, so a sign-in
 * there is separate from the WebView session CueFrame uses for automatic Studio posting.
 */
public final class TikTokBrowser {
    private static final String LOGIN_URL = "https://www.tiktok.com/login";

    private TikTokBrowser() {}

    private static Intent loginIntent() {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(LOGIN_URL));
        intent.addCategory(Intent.CATEGORY_BROWSABLE);
        return intent;
    }

    public static boolean canOpen(Context context) {
        try {
            return loginIntent().resolveActivity(context.getPackageManager()) != null;
        } catch (Exception ignored) {
            return false;
        }
    }

    /** Returns false when no browser could be opened. Safe to call from an Activity. */
    public static boolean openLogin(Context context) {
        try {
            context.startActivity(loginIntent());
            return true;
        } catch (Exception error) {
            Log.w("CueFrame", "Could not open TikTok login in the default browser", error);
            return false;
        }
    }
}
