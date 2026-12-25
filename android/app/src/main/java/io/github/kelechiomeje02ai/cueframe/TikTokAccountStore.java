package io.github.kelechiomeje02ai.cueframe;

import android.content.Context;
import android.content.SharedPreferences;

/** The TikTok profile shown in CueFrame after signing in through TikTok's own web page. */
public final class TikTokAccountStore {
    private static final String PREFS = "cueframe_tiktok_account";
    private final SharedPreferences prefs;

    public TikTokAccountStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String getHandle() {
        return prefs.getString("handle", "");
    }

    public String getNickname() {
        return prefs.getString("nickname", "");
    }

    public void save(String handle, String nickname) {
        prefs.edit()
                .putString("handle", handle == null ? "" : handle)
                .putString("nickname", nickname == null ? "" : nickname)
                .commit();
    }

    public void clear() {
        prefs.edit().remove("handle").remove("nickname").commit();
    }
}
