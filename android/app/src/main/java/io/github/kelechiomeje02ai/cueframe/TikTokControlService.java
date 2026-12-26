package io.github.kelechiomeje02ai.cueframe;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * TikTok-only AccessibilityService used by the "TikTok app control" fast route.
 *
 * While a scheduled CueFrame post is running, and only then, it reads TikTok's own post screen
 * and taps Next, writes the caption, selects the audience and taps Post (plus TikTok's
 * confirmation button). It never handles Android permission dialogs and never reads other apps,
 * because the service is restricted to TikTok's packages in tiktok_control_service.xml.
 * If this route fails before Post, AutoPostService falls back to the Studio WebView route.
 */
public class TikTokControlService extends AccessibilityService {
    private static final String TAG = "CueFrame";
    private static final String[] TIKTOK_PACKAGES = {
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.zhiliaoapp.musically.go"
    };

    private static final Pattern NEXT = Pattern.compile("^next$");
    private static final Pattern POST = Pattern.compile("^post(?: now)?$");
    private static final Pattern CONFIRM = Pattern.compile("^(?:confirm|post anyway|post now)$");
    private static final Pattern DISMISS = Pattern.compile("^(?:ok|okay|got it|not now|skip|try it|continue)$");
    private static final Pattern DONE = Pattern.compile("^(?:done|save)$");
    private static final Pattern CAPTION_HINT = Pattern.compile(
            ".*(?:caption|description|describe|say something|write something|add a description|add text|add a caption).*");
    private static final Pattern PRIVACY_VALUE = Pattern.compile(
            "^(?:everyone|friends|followers|mutual friends|only you|only me)(?: can (?:view|watch) this (?:post|video))?$");
    private static final Pattern PRIVACY_HEADING = Pattern.compile(
            "^who can (?:view|watch) this (?:post|video)$");
    private static final Pattern PRIVACY_BUCKET = Pattern.compile(
            "^(everyone|friends|mutual friends|followers|only you|only me)(?:\\b.*)?$");
    private static final String[] FAILURE_MARKERS = {
            "couldn't post", "could not post", "post failed", "failed to post",
            "something went wrong", "upload failed", "couldn't upload"
    };
    private static final String[] SUCCESS_MARKERS = {
            "your video has been posted", "your video is being uploaded", "video uploaded",
            "your video is now", "your video was posted", "posted to tiktok", "uploading video"
    };

    public interface Callback {
        void onFinished(String postId, boolean ok, String message, boolean clicked);
    }

    private static final Object JOB_LOCK = new Object();
    private static TikTokControlService instance;
    private static Job currentJob;
    private static Callback currentCallback;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private static final class Job {
        final String postId;
        final String caption;
        final String privacy;
        final long startedAt = System.currentTimeMillis();
        boolean postClicked = false;
        boolean captionSet = false;
        boolean privacySet = false;
        int captionAttempts = 0;
        long postClickedAt = 0;
        String lastAction = "";
        long lastActionAt = 0;

        Job(String postId, String caption, String privacy) {
            this.postId = postId;
            this.caption = caption == null ? "" : caption;
            this.privacy = privacy == null ? "everyone" : privacy;
        }
    }

    private final Runnable scanTask = new Runnable() {
        @Override
        public void run() {
            if (currentJob == null) return;
            try {
                step();
            } catch (Exception error) {
                Log.w(TAG, "TikTok app control step failed", error);
            }
            if (currentJob != null) handler.postDelayed(this, 450);
        }
    };

    /** True when the user enabled CueFrame's TikTok-only accessibility service. */
    public static boolean isEnabled(Context context) {
        ComponentName expected = new ComponentName(context, TikTokControlService.class);
        String enabled = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        for (String item : enabled.split(":")) {
            ComponentName name = ComponentName.unflattenFromString(item);
            if (expected.equals(name)) return true;
        }
        return false;
    }

    public static boolean isReady(Context context) {
        return isEnabled(context) && instance != null && Settings.canDrawOverlays(context);
    }

    public static boolean isConnected() {
        return instance != null;
    }

    /**
     * Starts a TikTok app posting attempt. Returns null when TikTok was opened, or a message
     * explaining why it couldn't start (the caller can fall back to the Studio route).
     */
    public static String start(Context context, Post post, Callback callback) {
        synchronized (JOB_LOCK) {
            if (instance == null) {
                return "TikTok app control isn't connected yet. Open CueFrame's accessibility setting once more.";
            }
            if (!Settings.canDrawOverlays(context)) {
                return "Allow CueFrame to display over other apps so it can bring TikTok to the front.";
            }
            if (!TikTokControlService.isInstalled(context)) {
                return "TikTok isn't installed on this phone.";
            }
            currentJob = new Job(post.id, post.caption, post.privacy);
            currentCallback = callback;
        }
        String error = TikTokShare.open(context, post);
        if (error != null) {
            synchronized (JOB_LOCK) {
                currentJob = null;
                currentCallback = null;
            }
            return error;
        }
        instance.beginLoop();
        return null;
    }

    public static boolean isInstalled(Context context) {
        return TikTokShare.isInstalled(context);
    }

    /** AutoPostService's timeout: fail the attempt and report whether Post had been clicked. */
    public static boolean abort(String message) {
        synchronized (JOB_LOCK) {
            if (currentJob == null) return false;
        }
        TikTokControlService service = instance;
        if (service == null) return false;
        service.finish(false, message, false);
        return true;
    }

    public static void cancel() {
        synchronized (JOB_LOCK) {
            currentJob = null;
            currentCallback = null;
        }
        TikTokControlService service = instance;
        if (service != null) service.handler.removeCallbacks(service.scanTask);
    }

    private void beginLoop() {
        handler.removeCallbacks(scanTask);
        handler.postDelayed(scanTask, 900);
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Log.i(TAG, "TikTok app control connected");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Polling in scanTask is enough; events only wake the service so it stays connected.
    }

    @Override
    public void onInterrupt() {
        // Nothing to cancel: the scan loop stops when the job ends.
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        handler.removeCallbacks(scanTask);
        synchronized (JOB_LOCK) {
            currentJob = null;
            currentCallback = null;
        }
        super.onDestroy();
    }

    private void finish(boolean ok, String message, boolean fallbackClicked) {
        Job job;
        Callback callback;
        synchronized (JOB_LOCK) {
            job = currentJob;
            callback = currentCallback;
            currentJob = null;
            currentCallback = null;
        }
        handler.removeCallbacks(scanTask);
        if (job != null && callback != null) {
            callback.onFinished(job.postId, ok, message, fallbackClicked || job.postClicked);
        }
    }

    private static boolean isTikTokPackage(String pkg) {
        if (pkg == null) return false;
        for (String name : TIKTOK_PACKAGES) if (name.equals(pkg)) return true;
        return false;
    }

    private static boolean isPermissionPackage(String pkg) {
        return pkg != null && (pkg.contains("permissioncontroller") || pkg.contains("packageinstaller"));
    }

    private static String clean(CharSequence value) {
        return value == null ? "" : value.toString().replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
    }

    private static String lower(CharSequence value) {
        return clean(value).toLowerCase(Locale.ROOT);
    }

    private static String label(AccessibilityNodeInfo node) {
        if (node == null) return "";
        String text = clean(node.getText());
        if (!text.isEmpty()) return text;
        return clean(node.getContentDescription());
    }

    private static String lowerLabel(AccessibilityNodeInfo node) {
        return label(node).toLowerCase(Locale.ROOT);
    }

    private void collectNodes(AccessibilityNodeInfo node, List<AccessibilityNodeInfo> out) {
        if (node == null) return;
        if (node.isVisibleToUser()) out.add(node);
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) collectNodes(child, out);
        }
    }

    private AccessibilityNodeInfo findByText(List<AccessibilityNodeInfo> nodes, Pattern pattern) {
        for (AccessibilityNodeInfo node : nodes) {
            if (pattern.matcher(lowerLabel(node)).matches()) return node;
        }
        return null;
    }

    private boolean clickNode(AccessibilityNodeInfo node) {
        if (node == null) return false;
        AccessibilityNodeInfo current = node;
        for (int depth = 0; depth < 5 && current != null; depth++) {
            if (current.isClickable()) {
                if (current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            }
            current = current.getParent();
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    private boolean canAct(Job job, String key, long cooldownMs) {
        long now = System.currentTimeMillis();
        if (key.equals(job.lastAction) && now - job.lastActionAt < cooldownMs) return false;
        job.lastAction = key;
        job.lastActionAt = now;
        return true;
    }

    private String privacyBucket(String value) {
        String v = value == null ? "" : value.toLowerCase(Locale.ROOT);
        if (v.startsWith("everyone")) return "everyone";
        if (v.startsWith("friends") || v.startsWith("mutual friends") || v.startsWith("followers")) return "friends";
        if (v.startsWith("only you") || v.startsWith("only me")) return "private";
        return "";
    }

    private String targetBucket(String privacy) {
        if ("friends".equals(privacy)) return "friends";
        if ("private".equals(privacy)) return "private";
        return "everyone";
    }

    private String bucketOfNode(AccessibilityNodeInfo node) {
        String label = lowerLabel(node);
        if (!PERMISSION_LABEL_GUARD(label)) return "";
        if (!PRIVACY_BUCKET.matcher(label).matches()) return "";
        return privacyBucket(label);
    }

    private static boolean PERMISSION_LABEL_GUARD(String label) {
        // Never let a long text/caption be mistaken for a privacy control.
        return label != null && label.length() <= 90;
    }

    private AccessibilityNodeInfo captionField(List<AccessibilityNodeInfo> nodes) {
        AccessibilityNodeInfo fallback = null;
        for (AccessibilityNodeInfo node : nodes) {
            if (!node.isEditable()) continue;
            if (fallback == null) fallback = node;
            String hint = clean(node.getHintText());
            String desc = clean(node.getContentDescription());
            if (CAPTION_HINT.matcher(hint.toLowerCase(Locale.ROOT)).matches()
                    || CAPTION_HINT.matcher(desc.toLowerCase(Locale.ROOT)).matches()) {
                return node;
            }
        }
        return fallback;
    }

    private boolean bodyHas(List<AccessibilityNodeInfo> nodes, String[] phrases) {
        for (AccessibilityNodeInfo node : nodes) {
            String text = lowerLabel(node);
            for (String phrase : phrases) if (text.contains(phrase)) return true;
        }
        return false;
    }

    private boolean hasLabel(List<AccessibilityNodeInfo> nodes, Pattern pattern) {
        return findByText(nodes, pattern) != null;
    }

    private void step() {
        Job job;
        synchronized (JOB_LOCK) {
            job = currentJob;
        }
        if (job == null) return;
        long now = System.currentTimeMillis();

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            if (!job.postClicked && now - job.startedAt > 80_000) {
                finish(false, "TikTok didn't open in time. Try again or use TikTok Studio.", false);
            }
            return;
        }
        String pkg = root.getPackageName() == null ? "" : root.getPackageName().toString();
        if (!isTikTokPackage(pkg)) {
            if (isPermissionPackage(pkg)) {
                finish(false, "TikTok asked for a permission. Open TikTok and grant it, then retry.", false);
                return;
            }
            if (job.postClicked && now - job.postClickedAt > 1500) {
                finish(true, "Posted through the TikTok app. Check your profile.", true);
            } else if (!job.postClicked && now - job.startedAt > 12_000) {
                finish(false, "Couldn't bring TikTok to the front. Allow 'Display over other apps' for CueFrame, then retry.", false);
            }
            return;
        }
        if (!job.postClicked && now - job.startedAt > 80_000) {
            finish(false, "TikTok didn't reach the Post screen in time. Try again or use TikTok Studio.", false);
            return;
        }
        if (job.postClicked && now - job.postClickedAt > 35_000) {
            finish(false, "TikTok didn't confirm the post. Check your TikTok profile before trying again.", true);
            return;
        }

        List<AccessibilityNodeInfo> nodes = new ArrayList<>();
        collectNodes(root, nodes);
        String body = bodyText(nodes);

        if (job.postClicked) {
            AccessibilityNodeInfo confirm = findByText(nodes, CONFIRM);
            if (confirm != null && canAct(job, "confirm", 800)) {
                clickNode(confirm);
                return;
            }
            AccessibilityNodeInfo dismiss = findByText(nodes, DISMISS);
            if (dismiss != null && canAct(job, "dismiss", 900)) {
                clickNode(dismiss);
                return;
            }
            if (bodyHas(nodes, FAILURE_MARKERS)) {
                finish(false, "TikTok reported that the post failed. Check your profile before trying again.", true);
                return;
            }
            if (bodyHas(nodes, SUCCESS_MARKERS) && now - job.postClickedAt > 500) {
                finish(true, "Posted through the TikTok app. Check your profile.", true);
                return;
            }
            boolean postVisible = hasLabel(nodes, POST);
            boolean captionVisible = captionField(nodes) != null;
            if (!postVisible && !captionVisible && now - job.postClickedAt > 1000) {
                finish(true, "Posted through the TikTok app. Check your profile.", true);
            }
            return;
        }

        // Not logged in? Stop with a clear reason instead of guessing or tapping a login form.
        AccessibilityNodeInfo captionNode = captionField(nodes);
        boolean postButtonVisible = hasLabel(nodes, POST);
        if (captionNode == null && !postButtonVisible && hasLabel(nodes, Pattern.compile("^(log in|sign up|log in to tiktok|sign up for tiktok)$"))) {
            finish(false, "TikTok app isn't signed in. Sign in to the TikTok app, then retry.", false);
            return;
        }

        AccessibilityNodeInfo dismiss = findByText(nodes, DISMISS);
        if (dismiss != null && canAct(job, "dismiss", 900)) {
            clickNode(dismiss);
            return;
        }

        // Cancel a privacy sheet? If open, its options have several distinct values.
        Set<String> privacyBuckets = new LinkedHashSet<>();
        for (AccessibilityNodeInfo node : nodes) {
            String bucket = bucketOfNode(node);
            if (!bucket.isEmpty()) privacyBuckets.add(bucket);
        }
        boolean privacyMenuOpen = privacyBuckets.size() >= 2;
        String target = targetBucket(job.privacy);
        if (privacyMenuOpen) {
            AccessibilityNodeInfo option = null;
            for (AccessibilityNodeInfo node : nodes) {
                if (target.equals(bucketOfNode(node))) { option = node; break; }
            }
            if (option != null && canAct(job, "privacy-pick-" + target, 1000)) {
                clickNode(option);
                return;
            }
            AccessibilityNodeInfo done = findByText(nodes, DONE);
            if (done != null && canAct(job, "privacy-done", 900)) {
                clickNode(done);
                return;
            }
            return;
        }
        String currentBucket = privacyBuckets.isEmpty() ? "" : privacyBuckets.iterator().next();
        if (!currentBucket.isEmpty()) {
            if (target.equals(currentBucket)) job.privacySet = true;
            else job.privacySet = false;
        }

        AccessibilityNodeInfo next = findByText(nodes, NEXT);
        if (next != null && canAct(job, "next", 900)) {
            clickNode(next);
            return;
        }

        // Caption.
        if (captionNode != null) {
            String existing = clean(captionNode.getText());
            if (job.caption.isEmpty()) {
                job.captionSet = true;
            } else if (existing.equals(job.caption)) {
                job.captionSet = true;
            } else if (canAct(job, "caption", 700)) {
                if (job.captionAttempts >= 4) {
                    finish(false, "Couldn't write the caption in the TikTok app. Switching to TikTok Studio.", false);
                    return;
                }
                job.captionAttempts++;
                captionNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
                Bundle args = new Bundle();
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, job.caption);
                boolean set = captionNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
                if (!set) {
                    // Some fields don't accept ACTION_SET_TEXT; try paste through the same field.
                    try {
                        android.content.ClipboardManager clipboard =
                                (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        if (clipboard != null) {
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("CueFrame caption", job.caption));
                            captionNode.performAction(AccessibilityNodeInfo.ACTION_PASTE);
                        }
                    } catch (Exception ignored) {}
                }
                return;
            }
        } else if (!job.caption.isEmpty()) {
            job.captionSet = false;
        }

        // Privacy control: open the audience row when its value isn't the requested one.
        if (!job.privacySet) {
            AccessibilityNodeInfo control = null;
            for (AccessibilityNodeInfo node : nodes) {
                String l = lowerLabel(node);
                if (PRIVACY_VALUE.matcher(l).matches() || PRIVACY_HEADING.matcher(l).matches()) {
                    control = node;
                    break;
                }
            }
            if (control != null && canAct(job, "privacy-open", 1000)) {
                clickNode(control);
                return;
            }
        }

        // Post only after the caption and audience have been verified.
        if (job.captionSet && job.privacySet) {
            AccessibilityNodeInfo post = findByText(nodes, POST);
            if (post != null && canAct(job, "post", 900)) {
                if (clickNode(post)) {
                    job.postClicked = true;
                    job.postClickedAt = System.currentTimeMillis();
                } else {
                    finish(false, "Couldn't tap TikTok's Post button. Try again or use TikTok Studio.", false);
                }
            }
        }
    }

    private String bodyText(List<AccessibilityNodeInfo> nodes) {
        StringBuilder out = new StringBuilder();
        for (AccessibilityNodeInfo node : nodes) {
            String text = lowerLabel(node);
            if (!text.isEmpty()) out.append(text).append('\n');
        }
        return out.toString();
    }
}
