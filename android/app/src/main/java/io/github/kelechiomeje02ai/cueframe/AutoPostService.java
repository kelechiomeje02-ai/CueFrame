package io.github.kelechiomeje02ai.cueframe;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.text.DateFormat;
import java.util.ArrayDeque;
import java.util.Date;

/**
 * CueFrame's foreground publishing worker. Automatic posts are claimed atomically at their due
 * time and driven through the installed TikTok app or TikTok Studio. A failure before Post is
 * clicked is retried safely with backoff; an uncertain result after Post is never auto-retried.
 */
public class AutoPostService extends Service {
    private static final String TAG = "CueFrame";
    public static final String ACTION_POST_NOW =
            "io.github.kelechiomeje02ai.cueframe.action.AUTO_POST_NOW";
    public static final String ACTION_SYNC =
            "io.github.kelechiomeje02ai.cueframe.action.AUTO_POST_SYNC";
    public static final String EXTRA_POST_ID = "post_id";
    private static final int NOTIFICATION_ID = 7001;
    private static final int MAX_LOCAL_ATTEMPTS = 3;
    private static final long[] RETRY_DELAYS_MS = {45_000L, 180_000L};
    private static final long EARLY_WAKE_TOLERANCE_MS = 20_000L;

    private static boolean running = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> localQueue = new ArrayDeque<>();
    private PostStore store;
    private TikTokAccountStore accountStore;
    private TikTokAutoPoster poster;
    private boolean appPosting = false;
    private boolean busy = false;
    private String activePostId = null;
    private PowerManager.WakeLock wakeLock;
    private String foregroundText = "CueFrame is ready to post your next scheduled video.";

    private final Runnable appTimeout = () -> {
        if (!appPosting) return;
        boolean reported = TikTokControlService.abort(
                "TikTok app took too long. Check your TikTok profile before trying again.");
        if (!reported) {
            handler.postDelayed(() -> {
                if (!appPosting) return;
                appPosting = false;
                Post post = store.get(activePostId);
                JSONObject result = new JSONObject();
                try {
                    result.put("ok", false);
                    result.put("clicked", true);
                    result.put("error", "TikTok app took too long. Check your TikTok profile before trying again.");
                } catch (JSONException ignored) {}
                handleFinished(post == null ? activePostId : post.id, result);
            }, 1500);
        }
    };

    public static boolean isRunning() { return running; }

    /** Start the foreground service when on-device Automatic work exists, otherwise stop it. */
    public static void reconcile(Context context) {
        PostStore store = new PostStore(context);
        boolean active = false;
        for (Post post : store.all()) {
            if (Post.POSTING.equals(post.state)
                    || (Post.SCHEDULED.equals(post.state) && "auto".equals(post.mode))) {
                active = true;
                break;
            }
        }
        Intent intent = new Intent(context, AutoPostService.class).setAction(ACTION_SYNC);
        if (active) {
            startForeground(context, intent);
        } else {
            context.stopService(intent);
        }
    }

    private static boolean startForeground(Context context, Intent intent) {
        try {
            context.startForegroundService(intent);
            return true;
        } catch (Exception error) {
            Log.w(TAG, "Could not start the auto-post service", error);
            return false;
        }
    }

    /** Trigger an immediate automatic post. Returns false if Android refused a background start. */
    public static boolean postNow(Context context, String postId) {
        return startForeground(context, new Intent(context, AutoPostService.class)
                .setAction(ACTION_POST_NOW)
                .putExtra(EXTRA_POST_ID, postId));
    }

    private static void addUnique(ArrayDeque<String> queue, String id) {
        if (id != null && !id.isEmpty() && !queue.contains(id)) queue.add(id);
    }

    private void ensureForeground(String text) {
        foregroundText = text;
        Notification notification = NotificationHelper.progressNotification(this, text);
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private String idleText() {
        Post next = null;
        for (Post post : store.all()) {
            if (!Post.SCHEDULED.equals(post.state) || !"auto".equals(post.mode) || post.dueAt <= 0) {
                continue;
            }
            if (next == null || post.dueAt < next.dueAt) next = post;
        }
        if (next == null) return "CueFrame is ready.";
        String time = DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(next.dueAt));
        return "Ready to post your next video at " + time + ". Keep CueFrame running.";
    }

    private boolean hasLocalScheduledWork() {
        for (Post post : store.all()) {
            if (Post.SCHEDULED.equals(post.state) && "auto".equals(post.mode)) return true;
        }
        return false;
    }

    /** Keep the CPU awake only while an upload is in flight. */
    private void holdWakeLock() {
        if (wakeLock == null) return;
        try {
            wakeLock.acquire(2 * 60 * 60 * 1000L);
        } catch (Exception error) {
            Log.w(TAG, "Could not hold a wake lock for posting", error);
        }
    }

    private void releaseWakeLock() {
        if (wakeLock == null) return;
        try {
            if (wakeLock.isHeld()) wakeLock.release();
        } catch (Exception ignored) {}
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        store = new PostStore(this);
        accountStore = new TikTokAccountStore(this);
        PowerManager power = getSystemService(PowerManager.class);
        if (power != null) {
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CueFrame:autoPost");
            wakeLock.setReferenceCounted(false);
        }
        store.recoverInterrupted();
        NotificationHelper.ensureChannel(this);
        ensureForeground(idleText());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        running = true;
        if (!busy) ensureForeground(idleText());
        String action = intent == null ? ACTION_SYNC : intent.getAction();
        String id = intent == null ? null : intent.getStringExtra(EXTRA_POST_ID);
        if (ACTION_POST_NOW.equals(action)) {
            addUnique(localQueue, id);
        }
        enqueueOverduePosts();
        pump();
        return START_STICKY;
    }

    /** Recover local Automatic posts whose due time passed while the service wasn't running. */
    private void enqueueOverduePosts() {
        long now = System.currentTimeMillis();
        for (Post post : store.all()) {
            if (!Post.SCHEDULED.equals(post.state) || !"auto".equals(post.mode) || post.dueAt <= 0) {
                continue;
            }
            if (post.dueAt > now) continue;
            if (now - post.dueAt > ReminderReceiver.GRACE_MS) {
                post.state = Post.MISSED;
                post.progress = 0;
                post.message = "The scheduled time passed while CueFrame wasn't running. Use Post now after checking the time.";
                store.save(post);
                NotificationHelper.notifyMissed(this, post);
                continue;
            }
            addUnique(localQueue, post.id);
        }
    }

    /** Take the first queued job and run it, or release the foreground service if idle. */
    private void pump() {
        if (busy) return;
        while (!localQueue.isEmpty()) {
            String id = localQueue.poll();
            // Claim state + dueAt atomically under the store lock. A stale alarm for a post that
            // the posting plan moved into the future returns null and is ignored.
            Post post = store.claimLocalScheduled(id, System.currentTimeMillis(), EARLY_WAKE_TOLERANCE_MS);
            if (post == null) continue;
            String signedIn = accountStore.getHandle();
            String accountProblem = null;
            if (signedIn.isEmpty()) {
                accountProblem = "TikTok sign-in expired before this post went out. Sign in to TikTok in CueFrame, then retry.";
            } else if (!post.account.isEmpty() && !post.account.equalsIgnoreCase(signedIn)) {
                accountProblem = "CueFrame is now signed in as @" + signedIn + ", but this post was scheduled for @"
                        + post.account + ". Sign in as the original account, or edit and reschedule the post.";
            }
            if (accountProblem != null) {
                post.state = Post.FAILED;
                post.message = accountProblem;
                post.progress = 0;
                post.uploadMs = 0;
                store.save(post);
                AlarmScheduler.cancel(this, post.id);
                NotificationHelper.notifyAutoResult(this, post, false);
                continue;
            }
            startLocalPost(id, post);
            return;
        }
        busy = false;
        activePostId = null;
        releaseWakeLock();
        if (hasLocalScheduledWork()) {
            ensureForeground(idleText());
        } else {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private void startLocalPost(String id, Post post) {
        busy = true;
        activePostId = id;
        holdWakeLock();
        ensureForeground("Posting to TikTok: " + preview(post));

        // Fast route: the installed TikTok app, driven by our TikTok-only accessibility service.
        if (TikTokControlService.isReady(this) && TikTokShare.isInstalled(this)) {
            appPosting = true;
            handler.postDelayed(appTimeout, 100_000);
            String appError = TikTokControlService.start(this, post,
                    new TikTokControlService.Callback() {
                        @Override
                        public void onFinished(String postId, boolean ok, String message, boolean clicked) {
                            if (!id.equals(postId)) return;
                            handleAppFinished(postId, ok, message, clicked);
                        }
                    });
            if (appError == null) {
                post.message = "Posting through the TikTok app…";
                store.save(post);
                ensureForeground("Posting to TikTok via app: " + preview(post));
                return;
            }
            handler.removeCallbacks(appTimeout);
            appPosting = false;
            Log.w(TAG, "TikTok app route couldn't start: " + appError);
            post.message = "Opening TikTok Studio…";
            store.save(post);
        }
        startStudioPoster(id, post);
    }

    private String preview(Post post) {
        String caption = post.caption == null ? "" : post.caption.replace('\n', ' ').trim();
        if (caption.isEmpty()) caption = post.videoName;
        return caption.length() > 90 ? caption.substring(0, 90) + "…" : caption;
    }

    private void startStudioPoster(String id, Post post) {
        poster = new TikTokAutoPoster(this, post, new TikTokAutoPoster.Listener() {
            @Override
            public void onStage(String text) {
                Post current = store.get(id);
                if (current != null && Post.POSTING.equals(current.state)) {
                    current.message = text;
                    if (text != null && !text.startsWith("Uploading")) {
                        if (text.startsWith("Writing") || text.startsWith("Setting")
                                || text.startsWith("Posting")) {
                            current.progress = 100;
                        }
                    }
                    store.save(current);
                }
                ensureForeground("Posting to TikTok: " + text);
            }

            @Override
            public void onProgress(int percent) {
                Post current = store.get(id);
                if (current != null && Post.POSTING.equals(current.state)) {
                    current.progress = Math.max(0, Math.min(100, percent));
                    current.message = "Uploading the video to TikTok… " + current.progress + "%";
                    store.save(current);
                    ensureForeground("Uploading to TikTok: " + current.progress + "% · " + preview(current));
                }
            }

            @Override
            public void onPostClicked() {
                Post current = store.get(id);
                if (current != null && Post.POSTING.equals(current.state)) {
                    current.message = "Posting to TikTok…";
                    current.progress = 100;
                    store.save(current);
                }
                ensureForeground("Posting to TikTok: waiting for confirmation…");
            }

            @Override
            public void onFinished(JSONObject result) {
                handleFinished(id, result);
            }
        });
        poster.start();
    }

    /**
     * The TikTok-app route finished. A success is final. If it failed before Post was tapped,
     * fall back to Studio. Once Post has been tapped, never retry automatically.
     */
    private void handleAppFinished(String id, boolean ok, String message, boolean clicked) {
        handler.removeCallbacks(appTimeout);
        appPosting = false;
        Post post = store.get(id);
        if (post == null || !Post.POSTING.equals(post.state)) {
            finishJob();
            return;
        }
        JSONObject result = new JSONObject();
        try {
            result.put("ok", ok);
            result.put("clicked", clicked);
            if (ok) result.put("note", message);
            else result.put("error", message);
        } catch (JSONException ignored) {}
        if (ok || clicked) {
            handleFinished(id, result);
            return;
        }
        Log.w(TAG, "TikTok app route failed before Post: " + message + " — trying TikTok Studio");
        post.message = "Opening TikTok Studio…";
        post.progress = 0;
        store.save(post);
        ensureForeground("Posting to TikTok via Studio: " + preview(post));
        startStudioPoster(id, post);
    }

    private void handleFinished(String id, JSONObject result) {
        handler.removeCallbacks(appTimeout);
        appPosting = false;
        if (poster != null) poster = null;
        Post post = store.get(id);
        if (post != null && Post.POSTING.equals(post.state)) {
            boolean ok = result.optBoolean("ok", false);
            boolean clicked = result.optBoolean("clicked", false);
            String kind = result.optString("kind", "");
            long uploadMs = Math.max(0, result.optLong("uploadMs", 0));
            if (uploadMs > 0) post.uploadMs = uploadMs;
            if (ok) {
                post.state = Post.PUBLISHED;
                post.progress = 100;
                post.link = result.optString("link", "");
                post.publishedAt = System.currentTimeMillis();
                post.message = result.optString("note", "");
                store.save(post);
                NotificationHelper.notifyAutoResult(this, post, true);
            } else {
                String error = result.optString("error", "TikTok did not accept the post. Try again.");
                post.message = error;
                if (clicked) {
                    // Post may have reached TikTok. This state is never retried automatically.
                    post.state = Post.REVIEW;
                    post.progress = 0;
                    store.save(post);
                    NotificationHelper.notifyAutoResult(this, post, false);
                } else if (!"not_connected".equals(kind) && post.attempts < MAX_LOCAL_ATTEMPTS
                        && !post.videoId.isEmpty()
                        && new File(store.videosDir(), post.videoId).isFile()) {
                    // Only a failure before the irreversible Post click is retried, with a
                    // growing delay. Nothing was published.
                    int delayIndex = Math.min(Math.max(0, post.attempts - 1), RETRY_DELAYS_MS.length - 1);
                    long retryAt = System.currentTimeMillis() + RETRY_DELAYS_MS[delayIndex];
                    post.state = Post.SCHEDULED;
                    post.dueAt = retryAt;
                    post.progress = 0;
                    post.publishedAt = 0;
                    post.sentAt = 0;
                    post.link = "";
                    String when = DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(retryAt));
                    post.message = "Attempt " + post.attempts + " stopped before Post (" + error
                            + "). Retrying automatically at " + when + ". Nothing was posted.";
                    store.save(post);
                    AlarmScheduler.cancel(this, id);
                    AlarmScheduler.schedule(this, post);
                } else {
                    post.state = Post.FAILED;
                    post.progress = 0;
                    store.save(post);
                    if ("not_connected".equals(kind)) accountStore.clear();
                    NotificationHelper.notifyAutoResult(this, post, false);
                }
            }
        }
        finishJob();
    }

    private void finishJob() {
        handler.removeCallbacks(appTimeout);
        appPosting = false;
        poster = null;
        busy = false;
        activePostId = null;
        releaseWakeLock();
        pump();
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        if (appPosting) TikTokControlService.cancel();
        appPosting = false;
        releaseWakeLock();
        if (poster != null) {
            poster.destroy();
            poster = null;
        }
        localQueue.clear();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
