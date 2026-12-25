package io.github.kelechiomeje02ai.cueframe;

import org.json.JSONException;
import org.json.JSONObject;

/** One local CueFrame entry, its publishing state and the result TikTok reported. */
public class Post {
    public static final String DRAFT = "draft";
    public static final String SCHEDULED = "scheduled";
    public static final String DUE = "due";
    public static final String SENT = "sent";
    public static final String MISSED = "missed";
    public static final String POSTING = "posting";
    public static final String PUBLISHED = "published";
    public static final String REVIEW = "review";
    public static final String FAILED = "failed";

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
    public long publishedAt = 0;
    public String privacy = "everyone";
    public String account = "";
    public String link = "";
    public String message = "";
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
            out.put("publishedAt", publishedAt);
            out.put("privacy", privacy);
            out.put("account", account);
            out.put("link", link);
            out.put("message", message);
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
        p.publishedAt = in.optLong("publishedAt", 0);
        p.privacy = in.optString("privacy", "everyone");
        if (!("everyone".equals(p.privacy) || "friends".equals(p.privacy) || "private".equals(p.privacy))) {
            p.privacy = "everyone";
        }
        p.account = in.optString("account", "");
        p.link = in.optString("link", "");
        p.message = in.optString("message", "");
        String state = in.optString("state", DRAFT);
        p.state = state.isEmpty() ? DRAFT : state;
        return p;
    }
}
