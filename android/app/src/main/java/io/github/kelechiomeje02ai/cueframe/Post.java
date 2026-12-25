package io.github.kelechiomeje02ai.cueframe;

import org.json.JSONException;
import org.json.JSONObject;

/** One local CueFrame entry. Nothing here is sent anywhere until the user opens TikTok. */
public class Post {
    public static final String DRAFT = "draft";
    public static final String SCHEDULED = "scheduled";
    public static final String DUE = "due";
    public static final String SENT = "sent";
    public static final String MISSED = "missed";

    public String id = "";
    public String caption = "";
    public String videoId = "";
    public String videoName = "";
    public String mime = "video/mp4";
    public long videoSize = 0;
    public long durationMs = 0;
    public long dueAt = 0;
    public long createdAt = 0;
    public long sentAt = 0;
    public String state = DRAFT;

    public JSONObject toJson() {
        JSONObject out = new JSONObject();
        try {
            out.put("id", id);
            out.put("caption", caption);
            out.put("videoId", videoId);
            out.put("videoName", videoName);
            out.put("mime", mime);
            out.put("videoSize", videoSize);
            out.put("durationMs", durationMs);
            out.put("dueAt", dueAt);
            out.put("createdAt", createdAt);
            out.put("sentAt", sentAt);
            out.put("state", state);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return out;
    }

    public static Post fromJson(JSONObject in) {
        Post p = new Post();
        p.id = in.optString("id", "");
        p.caption = in.optString("caption", "");
        p.videoId = in.optString("videoId", "");
        p.videoName = in.optString("videoName", "video");
        p.mime = in.optString("mime", "video/mp4");
        p.videoSize = in.optLong("videoSize", 0);
        p.durationMs = in.optLong("durationMs", 0);
        p.dueAt = in.optLong("dueAt", 0);
        p.createdAt = in.optLong("createdAt", 0);
        p.sentAt = in.optLong("sentAt", 0);
        String state = in.optString("state", DRAFT);
        p.state = state.isEmpty() ? DRAFT : state;
        return p;
    }
}
