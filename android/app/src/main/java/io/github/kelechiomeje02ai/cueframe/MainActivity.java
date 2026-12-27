package io.github.kelechiomeje02ai.cueframe;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.content.ContentResolver;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.util.Log;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.MimeTypeMap;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CueFrame for Android.
 *
 * The UI is a local HTML asset. Native code supplies the video picker, local queue, alarms,
 * notifications and the automatic TikTok Studio uploader. There is no CueFrame server; network
 * use is limited to TikTok's own login page and TikTok Studio, which TikTok itself serves.
 */
public class MainActivity extends Activity {
    private static final String TAG = "CueFrame";
    private static final int REQ_PICK_VIDEO = 1001;
    private static final int REQ_NOTIFICATION = 1002;
    private static final int REQ_AUTO_ALARM = 1003;
    private static final int REQ_AUTO_BATTERY = 1004;
    private static final String ONBOARDING_PREFS = "cueframe_onboarding";
    private static final String AUTO_PROMPT_KEY = "auto_prompt_v1";
    private static final long MAX_VIDEO_BYTES = 1024L * 1024L * 1024L;
    private static final long MIN_LEAD_MS = 120000L;
    private static final long BUFFER_RESCEDULE_BUFFER_MS = 10 * 60 * 1000L;
    private static final Pattern VIDEO_ID = Pattern.compile("^[a-f0-9-]{36}$");
    private static final Pattern HASHTAG = Pattern.compile("(?:^|\\s)#[\\p{L}\\p{N}_]+");

    private WebView webView;
    private PostStore store;
    private TikTokAccountStore accountStore;
    private BufferConfig bufferStore;
    private boolean pageReady = false;
    private int autoPromptStage = 0;
    private boolean autoPromptAlarmShown = false;
    private boolean autoPromptBatteryShown = false;
    private final Map<String, JSONObject> pendingVideos = new ConcurrentHashMap<>();
    private final Object bufferLock = new Object();
    private boolean bufferConnecting = false;
    private String bufferError = "";
    private String bufferPendingToken = "";
    private List<BufferClient.Channel> bufferChannels = new ArrayList<>();
    private int bufferGeneration = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new PostStore(this);
        accountStore = new TikTokAccountStore(this);
        bufferStore = new BufferConfig(this);
        if (!AutoPostService.isRunning()) store.recoverInterrupted();
        store.cleanupVideos(null);
        NotificationHelper.ensureChannel(this);
        AutoPostService.reconcile(this);

        getWindow().setStatusBarColor(Color.parseColor("#0C0D0F"));
        getWindow().setNavigationBarColor(Color.parseColor("#0C0D0F"));

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#0C0D0F"));
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setSupportZoom(false);
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                // The app UI is entirely local; never navigate away to a website.
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                pageReady = true;
                callJs("window.CueFrame && window.CueFrame.onNativeChange && window.CueFrame.onNativeChange();");
                maybeAutoPromptPermissions();
            }
        });
        webView.addJavascriptInterface(new Bridge(), "CueNative");
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true);
        }
        setContentView(webView);
        webView.loadUrl("file:///android_asset/www/index.html");
    }

    @Override
    protected void onResume() {
        super.onResume();
        AutoPostService.syncDueBuffer(this);
        if (pageReady) {
            callJs("window.CueFrame && window.CueFrame.onNativeChange && window.CueFrame.onNativeChange();");
        }
    }

    private void callJs(String script) {
        runOnUiThread(() -> {
            if (webView != null) webView.evaluateJavascript(script, null);
        });
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            runOnUiThread(() -> requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATION));
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIFICATION) {
            callJs("window.CueFrame && window.CueFrame.onNativeChange && window.CueFrame.onNativeChange();");
            if (autoPromptStage == 1) continueAutoPrompt();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_AUTO_ALARM || requestCode == REQ_AUTO_BATTERY) {
            continueAutoPrompt();
            return;
        }
        if (requestCode != REQ_PICK_VIDEO) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            callJs("window.CueFrame && window.CueFrame.onVideo && window.CueFrame.onVideo(null);");
            return;
        }
        importVideo(data.getData());
    }

    /**
     * First launch: walk through the system prompts CueFrame needs (notifications, exact
     * alarms, battery-optimisation exemption). Android does not let an app grant these itself,
     * but it can open each system dialog without waiting for the in-app banner to be tapped.
     */
    private void maybeAutoPromptPermissions() {
        if (autoPromptStage != 0) return;
        SharedPreferences prefs = getSharedPreferences(ONBOARDING_PREFS, MODE_PRIVATE);
        if (prefs.getBoolean(AUTO_PROMPT_KEY, false)) return;
        prefs.edit().putBoolean(AUTO_PROMPT_KEY, true).apply();
        autoPromptStage = 1;
        if (Build.VERSION.SDK_INT >= 33 && !NotificationHelper.notificationsAllowed(this)) {
            requestNotificationPermission();
            return;
        }
        continueAutoPrompt();
    }

    private boolean batteryOptimizationIgnored() {
        PowerManager power = getSystemService(PowerManager.class);
        return power == null || power.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void continueAutoPrompt() {
        if (autoPromptStage == 0) return;
        if (!autoPromptAlarmShown && !exactAlarmsAllowed() && Build.VERSION.SDK_INT >= 31) {
            autoPromptAlarmShown = true;
            autoPromptStage = 2;
            try {
                startActivityForResult(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:" + getPackageName())), REQ_AUTO_ALARM);
                return;
            } catch (Exception error) {
                Log.w(TAG, "Could not open exact alarm settings", error);
            }
        }
        if (!autoPromptBatteryShown && !batteryOptimizationIgnored()) {
            autoPromptBatteryShown = true;
            autoPromptStage = 3;
            try {
                startActivityForResult(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())), REQ_AUTO_BATTERY);
                return;
            } catch (Exception error) {
                Log.w(TAG, "Could not request battery optimisation exemption", error);
            }
        }
        autoPromptStage = 0;
        callJs("window.CueFrame && window.CueFrame.onNativeChange && window.CueFrame.onNativeChange();");
    }

    /** Copy the picked video into app-private storage so the later cue still works if it moves. */
    private void importVideo(final Uri uri) {
        new Thread(() -> {
            String error = null;
            JSONObject result = null;
            File target = null;
            try {
                ContentResolver resolver = getContentResolver();
                String name = null;
                long declaredSize = -1;
                try (Cursor cursor = resolver.query(uri,
                        new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
                    if (cursor != null && cursor.moveToFirst()) {
                        int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                        int sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE);
                        if (nameIndex >= 0) name = cursor.getString(nameIndex);
                        if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) declaredSize = cursor.getLong(sizeIndex);
                    }
                }

                String mime = resolver.getType(uri);
                if (mime == null || !mime.startsWith("video/")) {
                    mime = null;
                    if (name != null) {
                        int dot = name.lastIndexOf('.');
                        if (dot >= 0) {
                            String extension = name.substring(dot + 1).toLowerCase();
                            mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
                        }
                    }
                    if (mime == null || !mime.startsWith("video/")) mime = "video/mp4";
                }

                long duration = 0;
                int metadataWidth = 0;
                int metadataHeight = 0;
                int rotation = 0;
                float metadataRate = 0;
                MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                try {
                    retriever.setDataSource(this, uri);
                    String raw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                    if (raw != null) duration = Long.parseLong(raw);
                    String rawWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
                    String rawHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                    if (rawWidth != null) metadataWidth = Integer.parseInt(rawWidth);
                    if (rawHeight != null) metadataHeight = Integer.parseInt(rawHeight);
                    String rawRotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
                    if (rawRotation != null) rotation = Integer.parseInt(rawRotation);
                    String rawRate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE);
                    if (rawRate != null) metadataRate = Float.parseFloat(rawRate);
                } catch (Exception ignored) {
                    // Some containers do not expose a duration; the file still plays.
                } finally {
                    try { retriever.release(); } catch (Exception ignored) {}
                }

                if (declaredSize > MAX_VIDEO_BYTES) {
                    error = "Choose a video under 1 GB.";
                } else {
                    String videoId = UUID.randomUUID().toString();
                    File output = new File(store.videosDir(), videoId);
                    target = output;
                    long total = 0;
                    MessageDigest digest = MessageDigest.getInstance("SHA-256");
                    try (InputStream in = resolver.openInputStream(uri)) {
                        if (in == null) throw new IOException("The picker returned no readable video.");
                        try (OutputStream out = new FileOutputStream(output)) {
                            byte[] buffer = new byte[256 * 1024];
                            int read;
                            while ((read = in.read(buffer)) > 0) {
                                total += read;
                                if (total > MAX_VIDEO_BYTES) throw new IOException("Video is over 1 GB.");
                                out.write(buffer, 0, read);
                                digest.update(buffer, 0, read);
                            }
                            out.flush();
                        }
                    }
                    if (total <= 0) throw new IOException("Empty video file.");

                    // Buffer's help recommends checking codec/bitrate/resolution at upload time.
                    // Read them locally now so every publishing route can be preflighted.
                    String videoCodec = "";
                    String audioCodec = "";
                    int width = metadataWidth;
                    int height = metadataHeight;
                    float frameRate = metadataRate;
                    long bitrate = 0;
                    MediaExtractor extractor = new MediaExtractor();
                    try {
                        extractor.setDataSource(output.getAbsolutePath());
                        for (int i = 0; i < extractor.getTrackCount(); i++) {
                            MediaFormat format = extractor.getTrackFormat(i);
                            String trackMime = format.containsKey(MediaFormat.KEY_MIME)
                                    ? format.getString(MediaFormat.KEY_MIME) : "";
                            if (trackMime == null) trackMime = "";
                            if (trackMime.startsWith("video/") && videoCodec.isEmpty()) {
                                videoCodec = trackMime;
                                if (format.containsKey(MediaFormat.KEY_WIDTH)) {
                                    width = format.getInteger(MediaFormat.KEY_WIDTH);
                                }
                                if (format.containsKey(MediaFormat.KEY_HEIGHT)) {
                                    height = format.getInteger(MediaFormat.KEY_HEIGHT);
                                }
                                if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                                    frameRate = format.getInteger(MediaFormat.KEY_FRAME_RATE);
                                }
                                if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                                    bitrate = format.getInteger(MediaFormat.KEY_BIT_RATE);
                                }
                            } else if (trackMime.startsWith("audio/") && audioCodec.isEmpty()) {
                                audioCodec = trackMime;
                            }
                        }
                    } catch (Exception ignored) {
                        // Keep the retriever values; callers still get size, duration and privacy.
                    } finally {
                        try { extractor.release(); } catch (Exception ignored) {}
                    }
                    if (rotation == 90 || rotation == 270) {
                        int swap = width;
                        width = height;
                        height = swap;
                    }
                    if (bitrate <= 0 && duration > 0) bitrate = Math.round(total * 8000.0 / duration);

                    JSONObject video = new JSONObject();
                    video.put("videoId", videoId);
                    video.put("videoName", name == null || name.trim().isEmpty() ? "video" : name);
                    video.put("videoSize", total);
                    video.put("durationMs", duration);
                    video.put("mime", mime);
                    video.put("width", Math.max(0, width));
                    video.put("height", Math.max(0, height));
                    video.put("frameRate", Math.max(0, frameRate));
                    video.put("bitrate", Math.max(0, bitrate));
                    video.put("videoCodec", videoCodec);
                    video.put("audioCodec", audioCodec);
                    video.put("sha256", hex(digest.digest()));
                    pendingVideos.put(videoId, video);
                    result = video;
                }
            } catch (Exception failure) {
                Log.w(TAG, "Could not import the chosen video", failure);
                error = "Could not read that video. Try an MP4, MOV or WebM file under 1 GB.";
                if (target != null) {
                    //noinspection ResultOfMethodCallIgnored
                    target.delete();
                }
            }

            String message = error != null
                    ? "window.CueFrame && window.CueFrame.onVideoError(" + JSONObject.quote(error) + ");"
                    : "window.CueFrame && window.CueFrame.onVideo(" + (result == null ? "null" : result.toString()) + ");";
            callJs(message);
        }).start();
    }

    private static String okJson() {
        return "{\"ok\":true}";
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) out.append(String.format(Locale.US, "%02x", value & 0xff));
        return out.toString();
    }

    private static long nowMs() {
        return System.currentTimeMillis();
    }

    private static String errorJson(String message) {
        JSONObject out = new JSONObject();
        try {
            out.put("ok", false);
            out.put("error", message);
        } catch (JSONException ignored) {}
        return out.toString();
    }

    private static String errorJson(String message, String extraKey) {
        JSONObject out = new JSONObject();
        try {
            out.put("ok", false);
            out.put("error", message);
            out.put(extraKey, true);
        } catch (JSONException ignored) {}
        return out.toString();
    }

    private boolean exactAlarmsAllowed() {
        if (Build.VERSION.SDK_INT < 31) return true;
        AlarmManager manager = getSystemService(AlarmManager.class);
        return manager != null && manager.canScheduleExactAlarms();
    }

    private void launchExactAlarmSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception error) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) {}
        }
    }

    private void openExactAlarmAccess() {
        runOnUiThread(this::launchExactAlarmSettings);
    }

    private void openAccessibilityDetails() {
        try {
            Intent intent = new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS");
            intent.putExtra("android.provider.extra.ACCESSIBILITY_SERVICE_COMPONENT_NAME",
                    new ComponentName(this, TikTokControlService.class).flattenToString());
            startActivity(intent);
        } catch (Exception error) {
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (Exception ignored) {}
        }
    }

    private void openOverlaySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception error) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) {}
        }
    }

    private static String normalizeMode(String raw) {
        if ("buffer".equals(raw) || "notify".equals(raw)) return raw;
        return "auto";
    }

    private static int countHashtags(String caption) {
        int count = 0;
        Matcher matcher = HASHTAG.matcher(caption == null ? "" : caption);
        while (matcher.find()) count++;
        return count;
    }

    private static String extensionOf(String filename) {
        String name = filename == null ? "" : filename.toLowerCase(Locale.US);
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot);
    }

    /**
     * Buffer's TikTok rules, checked before bytes are uploaded: at most 1 GB, 3 seconds to
     * 10 minutes, at least 360 px on each side, one supported video file, a 2,200-character
     * caption and at most five hashtags. On-device posts keep their existing wider limits.
     */
    private String bufferEligibilityProblem(Post post) {
        if (post.caption != null && post.caption.length() > 2200) {
            return "Buffer accepts up to 2,200 characters per TikTok caption. Shorten it, or use Automatic on this phone.";
        }
        int tags = countHashtags(post.caption);
        if (tags > 5) {
            return "Buffer accepts up to 5 hashtags per TikTok post (this caption has " + tags
                    + "). Remove some, or use Automatic on this phone.";
        }
        String extension = extensionOf(post.videoName);
        if (!(".mp4".equals(extension) || ".mov".equals(extension) || ".m4v".equals(extension)
                || ".avi".equals(extension) || ".webm".equals(extension))) {
            return "Buffer Cloud accepts MP4, MOV, M4V, AVI or WebM video. Re-export as an H.264 MP4.";
        }
        if (post.durationMs < 3000 || post.durationMs > 600000) {
            return "Buffer's TikTok upload needs a video between 3 seconds and 10 minutes. Use Remind me for a longer clip.";
        }
        if (post.width <= 0 || post.height <= 0) {
            return "CueFrame couldn't read this video's dimensions. Re-import it (H.264 MP4 is best) before using Buffer Cloud.";
        }
        if (post.width < 360 || post.height < 360) {
            return "Buffer requires at least 360 × 360 pixels. Choose a higher-resolution video.";
        }
        if (post.videoSize <= 0 || post.videoSize > MAX_VIDEO_BYTES) {
            return "Buffer Cloud requires a nonempty video no larger than 1 GB.";
        }
        return "";
    }

    private String upsert(String payload, boolean schedule) {
        try {
            JSONObject in = new JSONObject(payload);
            String id = in.optString("id", "");
            Post old = id.isEmpty() ? null : store.get(id);
            if (old != null && (Post.POSTING.equals(old.state) || Post.STAGING.equals(old.state))) {
                return errorJson("CueFrame is still sending this video. Wait for it to finish before editing it.");
            }
            if (old != null && Post.SCHEDULED.equals(old.state) && "buffer".equals(old.mode)) {
                return errorJson("Cancel this Buffer Cloud schedule before editing it; that removes the remote Buffer post too.");
            }
            if (old != null && Post.REVIEW.equals(old.state) && "buffer".equals(old.mode)) {
                return errorJson("Check Buffer and TikTok before retrying this entry. Delete it and create a new schedule after you've checked.");
            }

            String caption = in.optString("caption", "").trim();
            if (caption.length() > 4000) return errorJson("A TikTok caption can be up to 4,000 characters.");
            String privacy = in.optString("privacy", "everyone");
            if (!("everyone".equals(privacy) || "friends".equals(privacy) || "private".equals(privacy))) {
                privacy = "everyone";
            }
            String mode = normalizeMode(in.optString("mode", "auto"));

            String videoId = in.optString("videoId", "");
            if (videoId.isEmpty() || !VIDEO_ID.matcher(videoId).matches()
                    || !new File(store.videosDir(), videoId).isFile()) {
                return errorJson("Choose a video first.");
            }

            JSONObject pending = pendingVideos.get(videoId);
            JSONObject fallback = pending != null ? pending : (old != null ? old.toJson() : null);
            String videoName = in.optString("videoName", "");
            if (videoName.isEmpty() && fallback != null) videoName = fallback.optString("videoName", "");
            if (videoName.isEmpty()) videoName = "video";

            long videoSize = in.optLong("videoSize", 0);
            if (videoSize <= 0) {
                videoSize = fallback != null ? fallback.optLong("videoSize", 0) : 0;
            }
            if (videoSize <= 0) videoSize = new File(store.videosDir(), videoId).length();
            long durationMs = in.optLong("durationMs", 0);
            if (durationMs <= 0 && fallback != null) durationMs = fallback.optLong("durationMs", 0);
            String mime = in.optString("mime", "");
            if (!mime.startsWith("video/")) {
                mime = fallback != null ? fallback.optString("mime", "video/mp4") : "video/mp4";
            }

            long dueAt = in.optLong("dueAt", 0);
            long now = System.currentTimeMillis();
            boolean useNextSlot = schedule && in.optBoolean("useNextSlot", false);
            if (useNextSlot) {
                dueAt = store.nextSlot(now, MIN_LEAD_MS, old == null ? null : old.id);
                if (dueAt <= 0) {
                    return errorJson("No free posting time is available. Add a time to your posting plan, or pick a date and time.");
                }
            }

            Post post = old != null ? old : new Post();
            if (old == null) {
                post.id = UUID.randomUUID().toString();
                post.createdAt = now;
            }
            post.caption = caption;
            post.videoId = videoId;
            post.videoName = videoName;
            post.videoSize = videoSize;
            post.durationMs = durationMs;
            post.mime = mime;
            post.privacy = privacy;
            post.mode = mode;
            post.width = in.optInt("width", fallback != null ? fallback.optInt("width", 0) : 0);
            post.height = in.optInt("height", fallback != null ? fallback.optInt("height", 0) : 0);
            post.frameRate = (float) in.optDouble("frameRate",
                    fallback != null ? fallback.optDouble("frameRate", 0) : 0);
            post.bitrate = in.optLong("bitrate", fallback != null ? fallback.optLong("bitrate", 0) : 0);
            post.videoCodec = in.optString("videoCodec",
                    fallback != null ? fallback.optString("videoCodec", "") : "");
            post.audioCodec = in.optString("audioCodec",
                    fallback != null ? fallback.optString("audioCodec", "") : "");
            post.sha256 = in.optString("sha256",
                    fallback != null ? fallback.optString("sha256", "") : "");

            if (schedule) {
                if (dueAt < now + MIN_LEAD_MS) {
                    return errorJson("Choose a time at least two minutes from now.");
                }
                if ("buffer".equals(mode)) {
                    BufferConfig config = new BufferConfig(this);
                    if (!config.isConnected()) {
                        return errorJson("Connect Buffer Cloud below before scheduling a Buffer post.");
                    }
                    String problem = bufferEligibilityProblem(post);
                    if (!problem.isEmpty()) return errorJson(problem);
                    post.account = config.accountLabel();
                } else {
                    if ("auto".equals(mode) && accountStore.getHandle().isEmpty()) {
                        return errorJson("Sign in to TikTok first so CueFrame can post for you. Or choose Remind me or connect Buffer Cloud.");
                    }
                    if (!NotificationHelper.notificationsAllowed(this)) {
                        requestNotificationPermission();
                        return errorJson("Allow notifications so CueFrame can cue you at the due time, then tap Schedule again.", "needsNotification");
                    }
                    if (!exactAlarmsAllowed()) {
                        openExactAlarmAccess();
                        return errorJson("Allow 'Alarms & reminders' so CueFrame can post at your exact time, then tap Schedule again.", "needsExactAlarm");
                    }
                    post.account = accountStore.getHandle();
                }
                post.dueAt = dueAt;
                post.sentAt = 0;
                post.publishedAt = 0;
                post.link = "";
                post.progress = 0;
                post.attempts = 0;
                post.uploadMs = 0;
                post.startedAt = 0;
                post.queueManaged = useNextSlot && !"buffer".equals(mode);
                post.bufferAssetId = "";
                post.bufferRemoteId = "";
                post.bufferOrgId = "";
                post.bufferChannelId = "";
                post.remoteStatus = "";
                post.remoteChecks = 0;
                if ("buffer".equals(mode)) {
                    BufferConfig bound = new BufferConfig(this);
                    post.bufferOrgId = bound.organizationId();
                    post.bufferChannelId = bound.channelId();
                    post.state = Post.STAGING;
                    post.message = "Waiting to upload to Buffer…";
                } else {
                    post.state = Post.SCHEDULED;
                    post.message = "";
                }
            } else {
                post.state = Post.DRAFT;
                if (dueAt > 0) post.dueAt = dueAt;
                post.sentAt = 0;
                post.publishedAt = 0;
                post.link = "";
                post.message = "";
                post.progress = 0;
                post.attempts = 0;
                post.queueManaged = false;
                post.bufferAssetId = "";
                post.bufferRemoteId = "";
                post.bufferOrgId = "";
                post.bufferChannelId = "";
                post.remoteStatus = "";
                post.remoteChecks = 0;
                AlarmScheduler.cancel(this, post.id);
            }

            // The post is persisted before any network work starts. A crash therefore leaves an
            // honest STAGING/REVIEW entry instead of losing the job or double-scheduling it.
            store.save(post);
            pendingVideos.remove(videoId);
            store.cleanupVideos(new HashSet<>(pendingVideos.keySet()));

            boolean exact = true;
            if (schedule && "buffer".equals(mode)) {
                AlarmScheduler.cancel(this, post.id);
                if (!AutoPostService.stageBuffer(this, post.id)) {
                    post.state = Post.FAILED;
                    post.message = "CueFrame couldn't start the Buffer upload. Check the queue and tap Retry now.";
                    store.save(post);
                    return errorJson(post.message);
                }
            } else if (schedule) {
                AlarmScheduler.cancel(this, post.id);
                exact = AlarmScheduler.schedule(this, post);
                AutoPostService.reconcile(this);
            } else {
                AutoPostService.reconcile(this);
            }

            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("exact", exact);
            out.put("postId", post.id);
            out.put("staging", schedule && "buffer".equals(mode));
            return out.toString();
        } catch (JSONException failure) {
            return errorJson("CueFrame couldn't read that post. Try again.");
        }
    }

    private void reflowPostingPlan(long now) {
        List<PostingPlan.Slot> plan = store.postingPlan();
        if (plan.isEmpty()) return; // Buffer keeps existing times when every slot is removed.
        List<Post> fixed = new ArrayList<>();
        List<Post> queued = new ArrayList<>();
        for (Post post : store.all()) {
            boolean holdsSlot = Post.SCHEDULED.equals(post.state) || Post.STAGING.equals(post.state)
                    || Post.POSTING.equals(post.state) || Post.DUE.equals(post.state);
            if (!holdsSlot) continue;
            if (Post.SCHEDULED.equals(post.state) && post.queueManaged && !"buffer".equals(post.mode)) {
                queued.add(post);
            } else {
                fixed.add(post);
            }
        }
        Collections.sort(queued, new Comparator<Post>() {
            @Override
            public int compare(Post a, Post b) {
                int due = Long.compare(a.dueAt, b.dueAt);
                return due != 0 ? due : Long.compare(a.createdAt, b.createdAt);
            }
        });
        for (Post post : queued) {
            long at = PostingPlan.nextAvailable(plan, fixed, now, MIN_LEAD_MS, null);
            if (at <= 0) break;
            // Compare-and-set under the store lock. If the service claimed this post while the
            // plan was being edited, leave the POSTING entry alone and do not reserve a slot.
            if (!store.rescheduleQueued(post.id, at)) continue;
            Post latest = store.get(post.id);
            if (latest != null && Post.SCHEDULED.equals(latest.state)) {
                AlarmScheduler.cancel(this, post.id);
                AlarmScheduler.schedule(this, latest);
            }
            // Reserve this slot for the next queued post.
            Post occupied = new Post();
            occupied.state = Post.SCHEDULED;
            occupied.dueAt = at;
            fixed.add(occupied);
        }
        AutoPostService.reconcile(this);
    }

    private JSONObject bufferStateJson() {
        JSONObject out = bufferStore.toJson();
        synchronized (bufferLock) {
            try {
                out.put("connecting", bufferConnecting);
                out.put("error", bufferError);
                out.put("pendingChoice", !bufferPendingToken.isEmpty());
                JSONArray channels = new JSONArray();
                for (BufferClient.Channel channel : bufferChannels) channels.put(channel.toJson());
                out.put("channels", channels);
            } catch (JSONException ignored) {}
        }
        return out;
    }

    private void notifyNativeChange() {
        callJs("window.CueFrame && window.CueFrame.onNativeChange && window.CueFrame.onNativeChange();");
    }

    /**
     * Read-only Buffer discovery using the API key supplied for this one action. If exactly one
     * healthy TikTok channel is found it is linked immediately; otherwise the UI offers a choice.
     */
    private String connectBuffer(String rawToken) {
        String token = rawToken == null ? "" : rawToken.trim();
        if (token.isEmpty()) return errorJson("Paste a Buffer API key first.");
        if (token.length() > 1000) return errorJson("That API key doesn't look valid.");
        final int generation;
        synchronized (bufferLock) {
            if (bufferConnecting) return errorJson("CueFrame is already connecting to Buffer.");
            bufferConnecting = true;
            bufferError = "";
            bufferChannels = new ArrayList<>();
            bufferPendingToken = "";
            generation = ++bufferGeneration;
        }
        notifyNativeChange();
        new Thread(() -> {
            String failure = null;
            List<BufferClient.Channel> found = new ArrayList<>();
            try {
                found = BufferClient.discover(token);
            } catch (BufferClient.BufferException error) {
                failure = error.getMessage();
            } catch (Exception error) {
                failure = "Couldn't connect to Buffer. Check your internet connection and try again.";
            }
            if (failure == null) {
                boolean anyHealthy = false;
                String firstIssue = "";
                for (BufferClient.Channel channel : found) {
                    if (channel.issue.isEmpty()) anyHealthy = true;
                    else if (firstIssue.isEmpty()) firstIssue = channel.issue;
                }
                if (!anyHealthy) {
                    failure = firstIssue.isEmpty()
                            ? "No usable TikTok channel was found in Buffer." : firstIssue;
                }
            }
            boolean changed = true;
            synchronized (bufferLock) {
                if (generation != bufferGeneration) {
                    changed = false;
                } else {
                    bufferConnecting = false;
                    if (failure != null) {
                        bufferError = failure;
                        bufferChannels = new ArrayList<>();
                        bufferPendingToken = "";
                    } else if (found.size() == 1 && found.get(0).issue.isEmpty()) {
                        BufferClient.Channel only = found.get(0);
                        bufferStore.saveLink(token, only.organizationId, only.workspace,
                                only.id, only.name, only.displayName);
                        bufferChannels = new ArrayList<>();
                        bufferPendingToken = "";
                        bufferError = "";
                    } else {
                        bufferChannels = found;
                        bufferPendingToken = token;
                        bufferError = "";
                    }
                }
            }
            if (changed) notifyNativeChange();
        }, "CueFrameBufferConnect").start();
        return "{\"ok\":true,\"pending\":true}";
    }

    private String chooseBufferChannel(String channelId) {
        synchronized (bufferLock) {
            BufferClient.Channel selected = null;
            for (BufferClient.Channel channel : bufferChannels) {
                if (channel.id.equals(channelId)) {
                    selected = channel;
                    break;
                }
            }
            if (selected == null) return errorJson("That Buffer channel is no longer available. Connect Buffer again.");
            if (!selected.issue.isEmpty()) return errorJson(selected.issue);
            if (bufferPendingToken.isEmpty()) return errorJson("Connect Buffer again to finish linking this channel.");
            bufferStore.saveLink(bufferPendingToken, selected.organizationId, selected.workspace,
                    selected.id, selected.name, selected.displayName);
            bufferPendingToken = "";
            bufferChannels = new ArrayList<>();
            bufferError = "";
        }
        notifyNativeChange();
        return okJson();
    }

    private String disconnectBuffer() {
        synchronized (bufferLock) {
            bufferGeneration++;
            bufferConnecting = false;
            bufferError = "";
            bufferChannels = new ArrayList<>();
            bufferPendingToken = "";
            bufferStore.clear();
        }
        notifyNativeChange();
        return okJson();
    }

    /** The only object exposed to the local WebView. Methods are synchronous unless noted. */
    private class Bridge {
        @JavascriptInterface
        public String getState() {
            JSONObject out = new JSONObject();
            try {
                JSONArray posts = new JSONArray();
                for (Post post : store.all()) posts.put(post.toJson());
                out.put("posts", posts);
                out.put("notificationsAllowed", NotificationHelper.notificationsAllowed(MainActivity.this));
                out.put("exactAlarmsAllowed", exactAlarmsAllowed());
                out.put("tiktokInstalled", TikTokShare.isInstalled(MainActivity.this));
                boolean controlEnabled = TikTokControlService.isEnabled(MainActivity.this);
                boolean overlayAllowed = Settings.canDrawOverlays(MainActivity.this);
                out.put("tiktokControlEnabled", controlEnabled);
                out.put("tiktokControlConnected", TikTokControlService.isConnected());
                out.put("overlayAllowed", overlayAllowed);
                out.put("tiktokControlReady", controlEnabled && TikTokControlService.isConnected()
                        && overlayAllowed && TikTokShare.isInstalled(MainActivity.this));
                out.put("version", "2.0.0");
                JSONArray tags = new JSONArray();
                for (String tag : store.tags()) tags.put(tag);
                out.put("tags", tags);
                JSONObject account = new JSONObject();
                String handle = accountStore.getHandle();
                account.put("signedIn", !handle.isEmpty());
                account.put("handle", handle);
                account.put("nickname", accountStore.getNickname());
                out.put("tiktokAccount", account);
                out.put("buffer", bufferStateJson());
                out.put("postingPlan", PostingPlan.toJson(store.postingPlan()));
                out.put("nextSlotAt", store.nextSlot(nowMs(), MIN_LEAD_MS, null));
            } catch (JSONException ignored) {}
            return out.toString();
        }

        @JavascriptInterface
        public String saveTags(String json) {
            try {
                JSONArray array = new JSONArray(json);
                List<String> proposed = new ArrayList<>();
                for (int i = 0; i < array.length(); i++) proposed.add(array.optString(i, ""));
                List<String> saved = store.saveTags(proposed);
                JSONArray clean = new JSONArray();
                for (String tag : saved) clean.put(tag);
                JSONObject out = new JSONObject();
                out.put("ok", true);
                out.put("tags", clean);
                return out.toString();
            } catch (JSONException failure) {
                return errorJson("Couldn't save that tag list. Try again.");
            }
        }

        @JavascriptInterface
        public String savePlan(String json) {
            try {
                JSONArray array = new JSONArray(json);
                store.savePostingPlan(array);
                reflowPostingPlan(System.currentTimeMillis());
                JSONObject out = new JSONObject();
                out.put("ok", true);
                out.put("postingPlan", PostingPlan.toJson(store.postingPlan()));
                out.put("nextSlotAt", store.nextSlot(nowMs(), MIN_LEAD_MS, null));
                return out.toString();
            } catch (JSONException failure) {
                return errorJson("Couldn't save those posting times. Try again.");
            }
        }

        @JavascriptInterface
        public String previewNextSlot(String excludeId) {
            JSONObject out = new JSONObject();
            try {
                out.put("ok", true);
                out.put("at", store.nextSlot(nowMs(), MIN_LEAD_MS,
                        excludeId == null || excludeId.isEmpty() ? null : excludeId));
            } catch (JSONException ignored) {}
            return out.toString();
        }

        @JavascriptInterface
        public String connectBuffer(String token) {
            return MainActivity.this.connectBuffer(token);
        }

        @JavascriptInterface
        public String chooseBufferChannel(String channelId) {
            return MainActivity.this.chooseBufferChannel(channelId);
        }

        @JavascriptInterface
        public String disconnectBuffer() {
            return MainActivity.this.disconnectBuffer();
        }

        @JavascriptInterface
        public String openBufferApiSettings() {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://publish.buffer.com/settings/api")));
                } catch (Exception error) {
                    Log.w(TAG, "Could not open Buffer API settings", error);
                }
            });
            return okJson();
        }

        @JavascriptInterface
        public String signInTikTok() {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(MainActivity.this, LoginActivity.class));
                } catch (Exception error) {
                    Log.w(TAG, "Could not open TikTok sign in", error);
                }
            });
            return okJson();
        }

        @JavascriptInterface
        public String signOutTikTok() {
            accountStore.clear();
            CookieManager cookies = CookieManager.getInstance();
            cookies.removeAllCookies(value -> cookies.flush());
            cookies.flush();
            return okJson();
        }

        @JavascriptInterface
        public String pickVideo() {
            runOnUiThread(() -> {
                try {
                    Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    picker.addCategory(Intent.CATEGORY_OPENABLE);
                    picker.setType("video/*");
                    picker.putExtra(Intent.EXTRA_LOCAL_ONLY, true);
                    startActivityForResult(picker, REQ_PICK_VIDEO);
                } catch (Exception error) {
                    callJs("window.CueFrame && window.CueFrame.onVideoError('No file picker is available on this phone.');");
                }
            });
            return "{\"pending\":true}";
        }

        @JavascriptInterface
        public String saveDraft(String payload) {
            return upsert(payload, false);
        }

        @JavascriptInterface
        public String schedulePost(String payload) {
            return upsert(payload, true);
        }

        @JavascriptInterface
        public String deletePost(String id) {
            Post post = store.get(id);
            if (post == null) return errorJson("That post is no longer in the queue.");
            if (Post.POSTING.equals(post.state) || Post.STAGING.equals(post.state)) {
                return errorJson("CueFrame is sending this video right now. Wait for it to finish before removing it.");
            }
            if (Post.SCHEDULED.equals(post.state) && "buffer".equals(post.mode)
                    && !post.bufferRemoteId.isEmpty()) {
                return errorJson("This post is scheduled in Buffer. Cancel it first so the remote post is removed too.");
            }
            AlarmScheduler.cancel(MainActivity.this, post.id);
            store.remove(post.id);
            store.cleanupVideos(new HashSet<>(pendingVideos.keySet()));
            AutoPostService.reconcile(MainActivity.this);
            return okJson();
        }

        @JavascriptInterface
        public String cancelSchedule(String id) {
            Post post = store.get(id);
            if (post == null) return errorJson("That post is no longer in the queue.");
            if (Post.POSTING.equals(post.state) || Post.STAGING.equals(post.state)) {
                return errorJson("CueFrame is posting this video right now and can't cancel it.");
            }
            if (!Post.SCHEDULED.equals(post.state)) {
                return errorJson("Only a scheduled post can be cancelled.");
            }
            if ("buffer".equals(post.mode) && !post.bufferRemoteId.isEmpty()) {
                if (!new BufferConfig(MainActivity.this).isConnected()) {
                    return errorJson("Reconnect Buffer to cancel this scheduled post, or cancel it in Buffer.");
                }
                if (!AutoPostService.cancelBuffer(MainActivity.this, post.id)) {
                    return errorJson("CueFrame couldn't start the Buffer cancellation. Try again.");
                }
                return "{\"ok\":true,\"pending\":true}";
            }
            AlarmScheduler.cancel(MainActivity.this, post.id);
            post.state = Post.DRAFT;
            post.dueAt = 0;
            post.sentAt = 0;
            post.progress = 0;
            post.attempts = 0;
            post.queueManaged = false;
            post.message = "";
            store.save(post);
            AutoPostService.reconcile(MainActivity.this);
            return okJson();
        }

        @JavascriptInterface
        public String syncBuffer(String id) {
            Post post = store.get(id);
            if (post == null) return errorJson("That post is no longer in the queue.");
            if (!"buffer".equals(post.mode) || post.bufferRemoteId.isEmpty()) {
                return errorJson("This post doesn't have a Buffer Cloud result to check.");
            }
            if (!Post.SCHEDULED.equals(post.state) && !Post.REVIEW.equals(post.state)) {
                return errorJson("This post doesn't need a Buffer status check right now.");
            }
            if (!new BufferConfig(MainActivity.this).isConnected()) {
                return errorJson("Reconnect Buffer to check this post.");
            }
            if (!AutoPostService.syncBuffer(MainActivity.this, post.id)) {
                return errorJson("CueFrame couldn't start a Buffer status check. Try again.");
            }
            return "{\"ok\":true,\"pending\":true}";
        }

        @JavascriptInterface
        public String sendNow(String id) {
            Post post = store.get(id);
            if (post == null) return errorJson("That post is no longer in the queue.");
            if (post.videoId.isEmpty()) return errorJson("Choose a video first.");
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, PostActivity.class)
                    .putExtra(AlarmScheduler.EXTRA_POST_ID, post.id)));
            return okJson();
        }

        @JavascriptInterface
        public String autoPostNow(String id) {
            Post post = store.get(id);
            if (post == null) return errorJson("That post is no longer in the queue.");
            boolean allowed = Post.SCHEDULED.equals(post.state) || Post.FAILED.equals(post.state)
                    || Post.MISSED.equals(post.state) || Post.REVIEW.equals(post.state);
            if (!allowed) return errorJson("This entry can't be posted right now.");
            if (post.videoId.isEmpty() || !new File(store.videosDir(), post.videoId).isFile()) {
                return errorJson("The saved video is missing. Edit the entry and choose the video again.");
            }
            if ("notify".equals(post.mode)) {
                return errorJson("This post uses Remind me. Tap Open TikTok to finish it yourself.");
            }
            if ("buffer".equals(post.mode)) {
                if (!Post.FAILED.equals(post.state) || !post.bufferRemoteId.isEmpty()
                        || !post.bufferAssetId.isEmpty()) {
                    return errorJson("Check Buffer first. To avoid a duplicate, this entry can only be retried after a Buffer upload that never created a post.");
                }
                BufferConfig config = new BufferConfig(MainActivity.this);
                if (!config.isConnected()) return errorJson("Connect Buffer Cloud before retrying this post.");
                String problem = bufferEligibilityProblem(post);
                if (!problem.isEmpty()) return errorJson(problem);
                long now = System.currentTimeMillis();
                if (post.dueAt < now + MIN_LEAD_MS) {
                    post.dueAt = now + BUFFER_RESCEDULE_BUFFER_MS;
                }
                post.account = config.accountLabel();
                post.bufferOrgId = config.organizationId();
                post.bufferChannelId = config.channelId();
                post.state = Post.STAGING;
                post.progress = 0;
                post.attempts = 0;
                post.startedAt = 0;
                post.uploadMs = 0;
                post.link = "";
                post.publishedAt = 0;
                post.sentAt = 0;
                post.remoteStatus = "";
                post.remoteChecks = 0;
                post.queueManaged = false;
                post.message = "Queued to upload to Buffer…";
                store.save(post);
                AlarmScheduler.cancel(MainActivity.this, post.id);
                if (!AutoPostService.stageBuffer(MainActivity.this, post.id)) {
                    post.state = Post.FAILED;
                    post.message = "CueFrame couldn't start the Buffer upload. Try again.";
                    store.save(post);
                    return errorJson(post.message);
                }
                return okJson();
            }
            String handle = accountStore.getHandle();
            if (handle.isEmpty()) return errorJson("Sign in to TikTok first so CueFrame can post for you.");
            AlarmScheduler.cancel(MainActivity.this, post.id);
            post.account = handle;
            post.state = Post.SCHEDULED;
            post.dueAt = System.currentTimeMillis();
            post.progress = 0;
            post.attempts = 0;
            post.uploadMs = 0;
            post.startedAt = 0;
            post.queueManaged = false;
            post.message = "Queued to post now…";
            post.link = "";
            post.publishedAt = 0;
            post.sentAt = 0;
            store.save(post);
            if (!AutoPostService.postNow(MainActivity.this, post.id)) {
                post.state = Post.FAILED;
                post.message = "CueFrame couldn't start the TikTok uploader. Try again.";
                store.save(post);
                return errorJson("CueFrame couldn't start the TikTok uploader. Try again.");
            }
            return okJson();
        }

        @JavascriptInterface
        public String openLink(String url) {
            try {
                Uri uri = Uri.parse(url);
                String host = uri.getHost();
                if (!"https".equals(uri.getScheme()) || host == null || !host.endsWith("tiktok.com")) {
                    return errorJson("That isn't a TikTok link.");
                }
                runOnUiThread(() -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    } catch (Exception error) {
                        Log.w(TAG, "Could not open the TikTok link", error);
                    }
                });
                return okJson();
            } catch (Exception error) {
                return errorJson("Couldn't open that TikTok link.");
            }
        }

        @JavascriptInterface
        public String snooze(String id, int minutes) {
            Post post = store.get(id);
            if (post == null) return errorJson("That post is no longer in the queue.");
            post.state = Post.SCHEDULED;
            post.dueAt = System.currentTimeMillis() + Math.max(1, minutes) * 60000L;
            store.save(post);
            boolean exact = AlarmScheduler.schedule(MainActivity.this, post);
            JSONObject out = new JSONObject();
            try {
                out.put("ok", true);
                out.put("exact", exact);
            } catch (JSONException ignored) {}
            return out.toString();
        }

        @JavascriptInterface
        public String requestNotifications() {
            if (Build.VERSION.SDK_INT >= 33 && !NotificationHelper.notificationsAllowed(MainActivity.this)) {
                requestNotificationPermission();
                return "true";
            }
            return "false";
        }

        @JavascriptInterface
        public String openExactAlarmSettings() {
            if (Build.VERSION.SDK_INT >= 31) {
                openExactAlarmAccess();
            }
            return "true";
        }

        @JavascriptInterface
        public String openTikTokControlSettings() {
            runOnUiThread(() -> {
                if (!TikTokControlService.isEnabled(MainActivity.this)) {
                    openAccessibilityDetails();
                } else if (!Settings.canDrawOverlays(MainActivity.this)) {
                    openOverlaySettings();
                } else {
                    openAccessibilityDetails();
                }
            });
            return okJson();
        }
    }
}
