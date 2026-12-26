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

import java.text.DateFormat;
import java.util.ArrayDeque;
import java.util.Date;

/**
 * A foreground service that runs CueFrame's on-device TikTok Studio uploader at the due time.
 * It starts when a person schedules a post; AlarmManager's exact alarm wakes/reminds it at the
 * scheduled moment. The persistent notification keeps Android from treating the upload as a
 * background task and shows what is happening.
 */
public class AutoPostService extends Service {
    private static final String TAG = "CueFrame";
    public static final String ACTION_POST_NOW =
            "io.github.kelechiomeje02ai.cueframe.action.AUTO_POST_NOW";
    public static final String ACTION_SYNC =
            "io.github.kelechiomeje02ai.cueframe.action.AUTO_POST_SYNC";
    public static final String EXTRA_POST_ID = "post_id";
    private static final int NOTIFICATION_ID = 7001;

    private static boolean running = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> queue = new ArrayDeque<>();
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

    /** Start the foreground service when there is scheduled work, otherwise stop it. */
    public static void reconcile(Context context) {
        PostStore store = new PostStore(context);
        boolean active = false;
        for (Post post : store.all()) {
            if (Post.SCHEDULED.equals(post.state) || Post.POSTING.equals(post.state)) {
                active = true;
                break;
            }
        }
        Intent intent = new Intent(context, AutoPostService.class).setAction(ACTION_SYNC);
        if (active) {
            try {
                context.startForegroundService(intent);
            } catch (Exception error) {
                Log.w(TAG, "Could not start the auto-post service", error);
            }
        } else {
            context.stopService(intent);
        }
    }

    /** Trigger an immediate automatic post. Returns false if Android refused a background start. */
    public static boolean postNow(Context context, String postId) {
        Intent intent = new Intent(context, AutoPostService.class)
                .setAction(ACTION_POST_NOW)
                .putExtra(EXTRA_POST_ID, postId);
        try {
            context.startForegroundService(intent);
            return true;
        } catch (Exception error) {
            Log.w(TAG, "Could not start a foreground auto-post", error);
            return false;
        }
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
            if (!Post.SCHEDULED.equals(post.state) || post.dueAt <= 0) continue;
            if (next == null || post.dueAt < next.dueAt) next = post;
        }
        if (next == null) return "CueFrame is ready.";
        String time = DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(next.dueAt));
        return "Ready to post your next video at " + time + ". Keep CueFrame running.";
    }

    private boolean hasScheduledWork() {
        for (Post post : store.all()) {
            if (Post.SCHEDULED.equals(post.state)) return true;
        }
        return false;
    }

    /** Keep the CPU awake only while an upload is in flight (screen off, deep idle, etc.). */
    private void holdWakeLock() {
        if (wakeLock == null) return;
        try {
            wakeLock.acquire(12 * 60 * 1000L);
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
        ensureForeground(busy ? foregroundText : idleText());
        if (intent != null) {
            String action = intent.getAction();
            if (ACTION_POST_NOW.equals(action)) {
                String id = intent.getStringExtra(EXTRA_POST_ID);
                if (id != null) {
                    Post post = store.get(id);
                    if (post != null && Post.SCHEDULED.equals(post.state)) {
                        queue.add(id);
                    }
                }
            }
        }
        enqueueOverduePosts();
        processNext();
        return START_STICKY;
    }

    /**
     * Recover a scheduled post whose due time passed while CueFrame's service wasn't running
     * (for example after the alarm was dropped or the phone was off). Anything due within the
     * last hour is posted now; older entries are marked Missed instead of posting stale content.
     */
    private void enqueueOverduePosts() {
        long now = System.currentTimeMillis();
        for (Post post : store.all()) {
            if (!Post.SCHEDULED.equals(post.state) || post.dueAt <= 0) continue;
            if (post.dueAt > now) continue;
            if (now - post.dueAt > ReminderReceiver.GRACE_MS) {
                post.state = Post.MISSED;
                post.message = "The scheduled time passed while CueFrame wasn't running. Use Post now after checking the time.";
                store.save(post);
                NotificationHelper.notifyMissed(this, post);
                continue;
            }
            if (!queue.contains(post.id)) queue.add(post.id);
        }
    }

    private void processNext() {
        if (busy) return;
        while (!queue.isEmpty()) {
            String id = queue.poll();
            Post post = store.get(id);
            if (post == null || !Post.SCHEDULED.equals(post.state)) continue;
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
                store.save(post);
                NotificationHelper.notifyAutoResult(this, post, false);
                continue;
            }
            busy = true;
            activePostId = id;
            post.state = Post.POSTING;
            post.message = "Opening TikTok…";
            post.link = "";
            post.publishedAt = 0;
            post.sentAt = 0;
            store.save(post);
            holdWakeLock();
            ensureForeground("Posting to TikTok: " + preview(post));

            // Fast route: the installed TikTok app, driven by our TikTok-only accessibility
            // service. Only used after the user has completed the TikTok app control setup.
            if (TikTokControlService.isReady(this) && TikTokShare.isInstalled(this)) {
                appPosting = true;
                handler.postDelayed(appTimeout, 100_000);
                final String appPostId = id;
                String appError = TikTokControlService.start(this, post,
                        new TikTokControlService.Callback() {
                            @Override
                            public void onFinished(String postId, boolean ok, String message, boolean clicked) {
                                if (!appPostId.equals(postId)) return;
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
            return;
        }
        busy = false;
        activePostId = null;
        releaseWakeLock();
        if (hasScheduledWork()) {
            ensureForeground(idleText());
        } else {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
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
                    store.save(current);
                }
                ensureForeground("Posting to TikTok: " + text);
            }

            @Override
            public void onPostClicked() {
                Post current = store.get(id);
                if (current != null && Post.POSTING.equals(current.state)) {
                    current.message = "Posting to TikTok…";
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
     * fall back to the existing Studio WebView route so the post still has a chance to go out.
     * Once Post has been tapped in the app, never retry automatically (avoid duplicates).
     */
    private void handleAppFinished(String id, boolean ok, String message, boolean clicked) {
        handler.removeCallbacks(appTimeout);
        appPosting = false;
        Post post = store.get(id);
        if (post == null || !Post.POSTING.equals(post.state)) {
            busy = false;
            activePostId = null;
            releaseWakeLock();
            processNext();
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
            if (ok) {
                post.state = Post.PUBLISHED;
                post.link = result.optString("link", "");
                post.publishedAt = System.currentTimeMillis();
                post.message = result.optString("note", "");
                store.save(post);
                NotificationHelper.notifyAutoResult(this, post, true);
            } else {
                String error = result.optString("error", "TikTok did not accept the post. Try again.");
                post.message = error;
                post.state = clicked ? Post.REVIEW : Post.FAILED;
                store.save(post);
                if ("not_connected".equals(kind)) {
                    accountStore.clear();
                }
                NotificationHelper.notifyAutoResult(this, post, false);
            }
        }
        busy = false;
        activePostId = null;
        releaseWakeLock();
        processNext();
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        handler.removeCallbacks(appTimeout);
        if (appPosting) TikTokControlService.cancel();
        appPosting = false;
        releaseWakeLock();
        if (poster != null) {
            poster.destroy();
            poster = null;
        }
        queue.clear();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
