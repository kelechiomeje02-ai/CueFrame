package io.github.kelechiomeje02ai.cueframe;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Optional Buffer Cloud connection. The API key is kept only in this app's private
 * SharedPreferences (backup is disabled), never in the WebView, a post, a log or an export.
 */
public final class BufferConfig {
    private static final String PREFS = "cueframe_buffer_v1";
    private static final String TOKEN = "api_key";
    private static final String ORG = "organization_id";
    private static final String WORKSPACE = "workspace";
    private static final String CHANNEL = "channel_id";
    private static final String CHANNEL_NAME = "channel_name";
    private static final String DISPLAY_NAME = "display_name";

    private final SharedPreferences prefs;

    public BufferConfig(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String token() { return prefs.getString(TOKEN, ""); }
    public String organizationId() { return prefs.getString(ORG, ""); }
    public String workspace() { return prefs.getString(WORKSPACE, ""); }
    public String channelId() { return prefs.getString(CHANNEL, ""); }
    public String channelName() { return prefs.getString(CHANNEL_NAME, ""); }
    public String displayName() { return prefs.getString(DISPLAY_NAME, ""); }

    public boolean isConnected() {
        return !token().isEmpty() && !organizationId().isEmpty() && !channelId().isEmpty();
    }

    public void saveLink(String token, String organizationId, String workspace,
                         String channelId, String channelName, String displayName) {
        prefs.edit()
                .putString(TOKEN, token)
                .putString(ORG, organizationId)
                .putString(WORKSPACE, workspace == null ? "" : workspace)
                .putString(CHANNEL, channelId)
                .putString(CHANNEL_NAME, channelName == null ? "" : channelName)
                .putString(DISPLAY_NAME, displayName == null ? "" : displayName)
                .commit();
    }

    public void clear() {
        prefs.edit().clear().commit();
    }

    public String accountLabel() {
        String name = channelName();
        if (name.isEmpty()) name = displayName();
        if (name.isEmpty()) name = "TikTok via Buffer";
        return name.startsWith("@") ? name : "@" + name;
    }

    /** Safe state for the local UI. It deliberately never includes the API key. */
    public JSONObject toJson() {
        JSONObject out = new JSONObject();
        try {
            out.put("connected", isConnected());
            out.put("workspace", workspace());
            out.put("channelId", channelId());
            out.put("channelName", channelName());
            out.put("displayName", displayName());
            out.put("accountLabel", isConnected() ? accountLabel() : "");
        } catch (JSONException ignored) {}
        return out;
    }
}
