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
    /** A Buffer Cloud post whose video is being uploaded or whose remote schedule is being confirmed. */
    public static final String STAGING = "staging";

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
    /** auto = on-device automatic post; notify = remind me to finish in TikTok; buffer = Buffer Cloud. */
    public String mode = "auto";
    /** True when this post was placed by the weekly posting plan and should move when the plan changes. */
    public boolean queueManaged = false;
    /** 0..100 upload progress for the on-device uploader or the Buffer Cloud upload. */
    public int progress = 0;
    /** How many automatic attempts have started. Used for safe, pre-Publish retries. */
    public int attempts = 0;
    public long uploadMs = 0;
    public long startedAt = 0;
    // Media preflight data captured once, at import, like Buffer's upload-time validation.
    public int width = 0;
    public int height = 0;
    public float frameRate = 0;
    public long bitrate = 0;
    public String videoCodec = "";
    public String audioCodec = "";
    public String sha256 = "";
    // Buffer Cloud hand-off. The API key is never stored on a post.
    public String bufferAssetId = "";
    public String bufferRemoteId = "";
    public String bufferOrgId = "";
    public String bufferChannelId = "";
    public String remoteStatus = "";
    public int remoteChecks = 0;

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
            out.put("mode", mode);
            out.put("queueManaged", queueManaged);
            out.put("progress", progress);
            out.put("attempts", attempts);
            out.put("uploadMs", uploadMs);
            out.put("startedAt", startedAt);
            out.put("width", width);
            out.put("height", height);
            out.put("frameRate", frameRate);
            out.put("bitrate", bitrate);
            out.put("videoCodec", videoCodec);
            out.put("audioCodec", audioCodec);
            out.put("sha256", sha256);
            out.put("bufferAssetId", bufferAssetId);
            out.put("bufferRemoteId", bufferRemoteId);
            out.put("bufferOrgId", bufferOrgId);
            out.put("bufferChannelId", bufferChannelId);
            out.put("remoteStatus", remoteStatus);
            out.put("remoteChecks", remoteChecks);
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
        String mode = in.optString("mode", "auto");
        p.mode = ("notify".equals(mode) || "buffer".equals(mode)) ? mode : "auto";
        p.queueManaged = in.optBoolean("queueManaged", false);
        p.progress = Math.max(0, Math.min(100, in.optInt("progress", 0)));
        p.attempts = Math.max(0, in.optInt("attempts", 0));
        p.uploadMs = Math.max(0, in.optLong("uploadMs", 0));
        p.startedAt = Math.max(0, in.optLong("startedAt", 0));
        p.width = Math.max(0, in.optInt("width", 0));
        p.height = Math.max(0, in.optInt("height", 0));
        p.frameRate = (float) Math.max(0, in.optDouble("frameRate", 0));
        p.bitrate = Math.max(0, in.optLong("bitrate", 0));
        p.videoCodec = in.optString("videoCodec", "");
        p.audioCodec = in.optString("audioCodec", "");
        p.sha256 = in.optString("sha256", "");
        p.bufferAssetId = in.optString("bufferAssetId", "");
        p.bufferRemoteId = in.optString("bufferRemoteId", "");
        p.bufferOrgId = in.optString("bufferOrgId", "");
        p.bufferChannelId = in.optString("bufferChannelId", "");
        p.remoteStatus = in.optString("remoteStatus", "");
        p.remoteChecks = Math.max(0, in.optInt("remoteChecks", 0));
        return p;
    }
}
