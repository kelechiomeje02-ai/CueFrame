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
import java.util.Locale;

/**
 * CueFrame's foreground publishing worker. Local automatic posts are claimed and driven through
 * TikTok at the due time. Optional Buffer Cloud posts upload to Buffer ahead of time; after the
 * video is stored, a single createPost call schedules the remote TikTok delivery. Buffer-only
 * status checks never start the on-device poster, and a failure before Post is clicked can be
 * retried safely without ever duplicating a post that may already be live.
 */
public class AutoPostService extends Service {
    private static final String TAG = "CueFrame";
    public static final String ACTION_POST_NOW =
            "io.github.kelechiomeje02ai.cueframe.action.AUTO_POST_NOW";
    public static final String ACTION_SYNC =
            "io.github.kelechiomeje02ai.cueframe.action.AUTO_POST_SYNC";
    public static final String ACTION_STAGE_BUFFER =
            "io.github.kelechiomeje02ai.cueframe.action.STAGE_BUFFER";
    public static final String ACTION_SYNC_BUFFER =
            "io.github.kelechiomeje02ai.cueframe.action.SYNC_BUFFER";
    public static final String ACTION_SYNC_ALL_BUFFER =
            "io.github.kelechiomeje02ai.cueframe.action.SYNC_ALL_BUFFER";
    public static final String ACTION_CANCEL_BUFFER =
            "io.github.kelechiomeje02ai.cueframe.action.CANCEL_BUFFER";
    public static final String EXTRA_POST_ID = "post_id";
    private static final int NOTIFICATION_ID = 7001;
    private static final int MAX_LOCAL_ATTEMPTS = 3;
    private static final long[] RETRY_DELAYS_MS = {45_000L, 180_000L};
    private static final long EARLY_WAKE_TOLERANCE_MS = 20_000L;

    private static boolean running = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> localQueue = new ArrayDeque<>();
    private final ArrayDeque<String> stageQueue = new ArrayDeque<>();
    private final ArrayDeque<String> syncQueue = new ArrayDeque<>();
    private final ArrayDeque<String> cancelQueue = new ArrayDeque<>();
    private PostStore store;
    private TikTokAccountStore accountStore;
    private TikTokAutoPoster poster;
    private BufferConfig bufferConfig;
    private boolean appPosting = false;
    private boolean busy = false;
    private String activePostId = null;
    private PowerManager.WakeLock wakeLock;
    private Thread bufferWorker;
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

    /** Start the foreground service when on-device work exists, otherwise stop it. */
    public static void reconcile(Context context) {
        PostStore store = new PostStore(context);
        boolean active = false;
        for (Post post : store.all()) {
            if (Post.STAGING.equals(post.state) || Post.POSTING.equals(post.state)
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

    /** Upload a Buffer Cloud post's video now, then create the remote scheduled post. */
    public static boolean stageBuffer(Context context, String postId) {
        return startForeground(context, new Intent(context, AutoPostService.class)
                .setAction(ACTION_STAGE_BUFFER)
                .putExtra(EXTRA_POST_ID, postId));
    }

    /** Refresh the local result from Buffer without starting the on-device TikTok uploader. */
    public static boolean syncBuffer(Context context, String postId) {
        return startForeground(context, new Intent(context, AutoPostService.class)
                .setAction(ACTION_SYNC_BUFFER)
                .putExtra(EXTRA_POST_ID, postId));
    }

    public static boolean cancelBuffer(Context context, String postId) {
        return startForeground(context, new Intent(context, AutoPostService.class)
                .setAction(ACTION_CANCEL_BUFFER)
                .putExtra(EXTRA_POST_ID, postId));
    }

    /** On app resume, catch up any Buffer Cloud post that is due but not confirmed locally. */
    public static void syncDueBuffer(Context context) {
        BufferConfig config = new BufferConfig(context);
        if (!config.isConnected()) return;
        PostStore store = new PostStore(context);
        long now = System.currentTimeMillis();
        for (Post post : store.all()) {
            if ("buffer".equals(post.mode) && Post.SCHEDULED.equals(post.state)
                    && !post.bufferRemoteId.isEmpty() && post.dueAt > 0
                    && post.dueAt <= now + 30_000L) {
                startForeground(context, new Intent(context, AutoPostService.class)
                        .setAction(ACTION_SYNC_ALL_BUFFER));
                return;
            }
        }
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
            if (Post.STAGING.equals(post.state)) return "Preparing your Buffer Cloud upload.";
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

    private boolean hasKeepAliveWork() {
        for (Post post : store.all()) {
            if (Post.STAGING.equals(post.state)
                    || (Post.SCHEDULED.equals(post.state) && "auto".equals(post.mode))) {
                return true;
            }
        }
        return false;
    }

    /** Keep the CPU awake only while an upload/status call is in flight. */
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
        bufferConfig = new BufferConfig(this);
        PowerManager power = getSystemService(PowerManager.class);
        if (power != null) {
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CueFrame:autoPost");
            wakeLock.setReferenceCounted(false);
        }
        // A brand-new staging request has startedAt == 0 and must survive until onStartCommand.
        store.recoverInterrupted(false);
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
        } else if (ACTION_STAGE_BUFFER.equals(action)) {
            addUnique(stageQueue, id);
        } else if (ACTION_SYNC_BUFFER.equals(action)) {
            addUnique(syncQueue, id);
        } else if (ACTION_CANCEL_BUFFER.equals(action)) {
            addUnique(cancelQueue, id);
        } else if (ACTION_SYNC_ALL_BUFFER.equals(action)) {
            long now = System.currentTimeMillis();
            for (Post post : store.all()) {
                if ("buffer".equals(post.mode) && Post.SCHEDULED.equals(post.state)
                        && !post.bufferRemoteId.isEmpty() && post.dueAt > 0
                        && post.dueAt <= now + 30_000L) {
                    addUnique(syncQueue, post.id);
                }
            }
        }
        if (!ACTION_STAGE_BUFFER.equals(action)) {
            // A START_STICKY restart or ordinary sync can still have a staging entry that was
            // created just before Android killed the service. Resume it rather than drop it.
            for (Post post : store.all()) {
                if (Post.STAGING.equals(post.state)) addUnique(stageQueue, post.id);
            }
        }
        enqueueOverduePosts();
        pump();
        return START_STICKY;
    }

    /** Recover local posts whose due time passed while the service wasn't running. */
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
            // Claim state+dueAt atomically under the store lock. A stale alarm for a post
            // that plan reflow moved into the future returns null; a concurrent claim by the
            // service also returns null for the loser.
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
        while (!stageQueue.isEmpty()) {
            String id = stageQueue.poll();
            Post post = store.get(id);
            if (post == null || !Post.STAGING.equals(post.state) || !"buffer".equals(post.mode)) {
                continue;
            }
            BufferConfig config = new BufferConfig(this);
            if (!config.isConnected()) {
                post.state = Post.FAILED;
                post.progress = 0;
                post.message = "Connect Buffer before retrying this Buffer Cloud post.";
                store.save(post);
                NotificationHelper.notifyAutoResult(this, post, false);
                continue;
            }
            startBufferUpload(id, post, config);
            return;
        }
        while (!syncQueue.isEmpty()) {
            String id = syncQueue.poll();
            Post post = store.get(id);
            if (post == null || (!Post.SCHEDULED.equals(post.state) && !Post.REVIEW.equals(post.state))
                    || !"buffer".equals(post.mode)
                    || post.bufferRemoteId.isEmpty()) {
                continue;
            }
            if (!bufferConfig.isConnected()) continue;
            startBufferSync(id, post);
            return;
        }
        while (!cancelQueue.isEmpty()) {
            String id = cancelQueue.poll();
            Post post = store.get(id);
            if (post == null || !Post.SCHEDULED.equals(post.state) || !"buffer".equals(post.mode)
                    || post.bufferRemoteId.isEmpty()) {
                continue;
            }
            if (!bufferConfig.isConnected()) {
                post.message = "Reconnect Buffer to cancel this scheduled post, or cancel it in Buffer.";
                store.save(post);
                continue;
            }
            startBufferCancel(id, post);
            return;
        }
        busy = false;
        activePostId = null;
        releaseWakeLock();
        if (hasKeepAliveWork()) {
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

    // ── Buffer Cloud staging, sync and cancel ───────────────────────────

    private void startBufferUpload(String id, Post post, BufferConfig config) {
        final String token = config.token();
        final String organizationId = config.organizationId();
        final String channelId = config.channelId();
        final String accountLabel = config.accountLabel();
        busy = true;
        activePostId = id;
        post.startedAt = System.currentTimeMillis();
        post.attempts++;
        post.progress = 0;
        post.uploadMs = 0;
        post.bufferAssetId = "";
        post.bufferRemoteId = "";
        post.bufferOrgId = config.organizationId();
        post.bufferChannelId = config.channelId();
        post.remoteStatus = "uploading";
        post.remoteChecks = 0;
        post.link = "";
        post.publishedAt = 0;
        post.sentAt = 0;
        post.account = accountLabel;
        post.message = "Uploading to Buffer…";
        store.save(post);
        holdWakeLock();
        ensureForeground("Uploading to Buffer: " + preview(post));
        final File video = new File(store.videosDir(), post.videoId);
        bufferWorker = new Thread(() -> {
            try {
                String assetId = BufferClient.uploadVideo(video, post.videoName, token,
                        organizationId, percent -> handler.post(() -> {
                            if (!busy || !id.equals(activePostId)) return;
                            Post current = store.get(id);
                            if (current == null || !Post.STAGING.equals(current.state)) return;
                            if (current.progress == percent) return;
                            current.progress = percent;
                            current.message = "Uploading to Buffer… " + percent + "%";
                            store.save(current);
                            ensureForeground("Uploading to Buffer: " + percent + "% · " + preview(current));
                        }));
                if (Thread.currentThread().isInterrupted()) return;
                Post current = store.get(id);
                if (current == null || !Post.STAGING.equals(current.state)) {
                    handler.post(this::finishJob);
                    return;
                }
                current.bufferAssetId = assetId;
                current.progress = 100;
                current.message = "Scheduling in Buffer…";
                store.save(current);
                if (current.dueAt <= System.currentTimeMillis() + 120000L) {
                    // A slow upload must never turn into a createPost with an already-expired
                    // dueAt. Nothing has been scheduled remotely yet, so this is a safe failure.
                    handler.post(() -> failBufferStage(id, false,
                            "The upload finished too close to its scheduled time, so nothing was scheduled in Buffer. Edit this post and choose a new time, then tap Retry now."));
                    return;
                }
                handler.post(() -> {
                    if (busy && id.equals(activePostId)) {
                        ensureForeground("Scheduling in Buffer: " + preview(current));
                    }
                });
                JSONObject remote = BufferClient.createPost(token, channelId, current, assetId);
                if (Thread.currentThread().isInterrupted()) return;
                handler.post(() -> completeBufferStage(id, assetId, remote));
            } catch (BufferClient.BufferUncertain error) {
                String message = error.getMessage();
                handler.post(() -> failBufferStage(id, true, message));
            } catch (BufferClient.BufferException error) {
                String message = error.getMessage();
                handler.post(() -> failBufferStage(id, false, message));
            } catch (Exception error) {
                Log.w(TAG, "Buffer upload failed unexpectedly", error);
                handler.post(() -> failBufferStage(id, false,
                        "Buffer upload failed unexpectedly. Check your connection and try again."));
            }
        }, "CueFrameBufferUpload");
        bufferWorker.start();
    }

    private void completeBufferStage(String id, String assetId, JSONObject remote) {
        Post post = store.get(id);
        if (post == null || !Post.STAGING.equals(post.state)) {
            finishJob();
            return;
        }
        long now = System.currentTimeMillis();
        post.state = Post.SCHEDULED;
        post.bufferAssetId = assetId;
        post.bufferRemoteId = remote.optString("id", "");
        post.remoteStatus = remote.optString("status", "scheduled");
        post.remoteChecks = 0;
        post.progress = 100;
        post.uploadMs = post.startedAt > 0 ? Math.max(0, now - post.startedAt) : 0;
        post.message = "Upload complete. Buffer Cloud will publish this to TikTok at the scheduled time.";
        store.save(post);
        long checkAt = Math.max(System.currentTimeMillis() + 5000L, post.dueAt + 10_000L);
        AlarmScheduler.scheduleBufferCheck(this, post, checkAt);
        NotificationHelper.notifyBufferScheduled(this, post);
        finishJob();
    }

    private void failBufferStage(String id, boolean uncertain, String error) {
        Post post = store.get(id);
        if (post == null || !Post.STAGING.equals(post.state)) {
            finishJob();
            return;
        }
        post.progress = 0;
        if (uncertain) {
            post.state = Post.REVIEW;
            post.message = "Buffer may have received the schedule request, but CueFrame couldn't confirm it. Check Buffer before trying again."
                    + (error == null || error.isEmpty() ? "" : " (" + error + ")");
        } else {
            post.state = Post.FAILED;
            post.bufferAssetId = "";
            post.bufferRemoteId = "";
            post.bufferOrgId = "";
            post.bufferChannelId = "";
            post.remoteStatus = "";
            post.message = error == null || error.isEmpty()
                    ? "Buffer could not schedule this video. Check your connection and try again." : error;
        }
        store.save(post);
        NotificationHelper.notifyAutoResult(this, post, false);
        finishJob();
    }

    private boolean bufferBindingMatches(Post post, BufferConfig config) {
        // Entries created before binding IDs existed remain manageable; new entries check both
        // workspace/organisation and channel so another Buffer account's NOT_FOUND is never
        // mistaken for "already cancelled" or used to change this post's status.
        if (post.bufferOrgId == null || post.bufferOrgId.isEmpty()
                || post.bufferChannelId == null || post.bufferChannelId.isEmpty()) return true;
        return post.bufferOrgId.equals(config.organizationId())
                && post.bufferChannelId.equals(config.channelId());
    }

    private void startBufferSync(String id, Post post) {
        BufferConfig config = new BufferConfig(this);
        if (!config.isConnected()) {
            finishJob();
            return;
        }
        if (!bufferBindingMatches(post, config)) {
            post.message = "This post belongs to a different Buffer workspace or TikTok channel. Reconnect the original Buffer link, then tap Sync result.";
            store.save(post);
            finishJob();
            return;
        }
        final String token = config.token();
        final String remoteId = post.bufferRemoteId;
        busy = true;
        activePostId = id;
        holdWakeLock();
        ensureForeground("Checking Buffer status: " + preview(post));
        bufferWorker = new Thread(() -> {
            try {
                JSONObject remote = BufferClient.status(token, remoteId);
                handler.post(() -> completeBufferSync(id, remote, null));
            } catch (BufferClient.BufferException error) {
                handler.post(() -> completeBufferSync(id, null, error));
            } catch (Exception error) {
                Log.w(TAG, "Buffer status check failed", error);
                handler.post(() -> completeBufferSync(id, null,
                        new BufferClient.BufferException("Could not reach Buffer.")));
            }
        }, "CueFrameBufferSync");
        bufferWorker.start();
    }

    private void completeBufferSync(String id, JSONObject remote, BufferClient.BufferException error) {
        Post post = store.get(id);
        if (post == null || (!Post.SCHEDULED.equals(post.state) && !Post.REVIEW.equals(post.state))
                || !"buffer".equals(post.mode)) {
            finishJob();
            return;
        }
        long now = System.currentTimeMillis();
        if (error != null) {
            String message = error.getMessage() == null ? "" : error.getMessage();
            if (error instanceof BufferClient.BufferNotFound || message.startsWith("Buffer no longer lists")) {
                post.state = Post.REVIEW;
                post.remoteStatus = "removed";
                post.message = "Buffer no longer has this scheduled post. Check Buffer and TikTok before retrying.";
                store.save(post);
                AlarmScheduler.cancel(this, id);
                NotificationHelper.notifyAutoResult(this, post, false);
            } else {
                post.remoteChecks++;
                post.message = "Couldn't check Buffer yet: " + message + " CueFrame will try again.";
                store.save(post);
                long delay = post.remoteChecks <= 5 ? 120_000L : 300_000L;
                AlarmScheduler.scheduleBufferCheck(this, post, now + delay);
            }
            finishJob();
            return;
        }
        NotificationHelper.cancelBufferScheduled(this, post);
        String remoteStatus = remote == null ? "" : remote.optString("status", "").toLowerCase(Locale.US);
        post.remoteStatus = remoteStatus;
        post.remoteChecks++;
        if ("sent".equals(remoteStatus) || "published".equals(remoteStatus)
                || "complete".equals(remoteStatus) || "completed".equals(remoteStatus)) {
            post.state = Post.PUBLISHED;
            post.progress = 100;
            post.publishedAt = now;
            post.link = remote.isNull("externalLink") ? "" : remote.optString("externalLink", "");
            post.message = "Buffer reports this video was sent to TikTok. If it isn't visible yet, TikTok may still be processing it.";
            store.save(post);
            AlarmScheduler.cancel(this, id);
            NotificationHelper.notifyAutoResult(this, post, true);
        } else if ("error".equals(remoteStatus) || "failed".equals(remoteStatus)) {
            String reason = BufferClient.remoteError(remote);
            post.state = Post.FAILED;
            post.progress = 0;
            post.message = reason.isEmpty()
                    ? "Buffer couldn't publish this video to TikTok. Open Buffer for details, then retry or edit."
                    : "Buffer couldn't publish this video: " + reason;
            store.save(post);
            AlarmScheduler.cancel(this, id);
            NotificationHelper.notifyAutoResult(this, post, false);
        } else if ("scheduled".equals(remoteStatus) || "sending".equals(remoteStatus)
                || "processing".equals(remoteStatus) || "publishing".equals(remoteStatus)
                || "pending".equals(remoteStatus) || "queued".equals(remoteStatus)) {
            boolean due = now >= post.dueAt + 30_000L;
            // A REVIEW entry may have been an ambiguous createPost whose remote post exists.
            // A successful status read proves the schedule, so move it back to Scheduled.
            post.state = Post.SCHEDULED;
            post.progress = 100;
            post.message = ("scheduled".equals(remoteStatus) || "pending".equals(remoteStatus)
                    || "queued".equals(remoteStatus))
                    ? "Scheduled via Buffer Cloud. Buffer will publish this to TikTok at the scheduled time."
                    : "Buffer is sending this video to TikTok…";
            if (due) {
                long delay = post.remoteChecks <= 5 ? 60_000L : 300_000L;
                post.message += " Checking the result automatically.";
                AlarmScheduler.scheduleBufferCheck(this, post, now + delay);
            } else {
                // A pre-due check (ambiguous cancel, REVIEW sync) may have consumed the only
                // scheduled check. Always arm the real due-time check again while active.
                AlarmScheduler.scheduleBufferCheck(this, post,
                        Math.max(now + 5000L, post.dueAt + 10_000L));
            }
            store.save(post);
        } else {
            post.message = "Buffer reports status “" + (remoteStatus.isEmpty() ? "unknown" : remoteStatus)
                    + "”. CueFrame will check again.";
            store.save(post);
            AlarmScheduler.scheduleBufferCheck(this, post, now + 300_000L);
        }
        finishJob();
    }

    private void startBufferCancel(String id, Post post) {
        BufferConfig config = new BufferConfig(this);
        if (!config.isConnected()) {
            finishJob();
            return;
        }
        if (!bufferBindingMatches(post, config)) {
            post.message = "This post was scheduled under a different Buffer workspace or TikTok channel. Reconnect the original Buffer link to cancel it, or cancel it in Buffer.";
            store.save(post);
            finishJob();
            return;
        }
        final String token = config.token();
        final String remoteId = post.bufferRemoteId;
        busy = true;
        activePostId = id;
        holdWakeLock();
        ensureForeground("Cancelling in Buffer: " + preview(post));
        bufferWorker = new Thread(() -> {
            try {
                BufferClient.cancel(token, remoteId);
                handler.post(() -> completeBufferCancel(id, null));
            } catch (BufferClient.BufferNotFound alreadyGone) {
                // DELETE is not idempotent from the UI's point of view: a lost response followed
                // by a retry can return NOT_FOUND. The remote post is gone, so finish the cancel.
                handler.post(() -> completeBufferCancel(id, null));
            } catch (BufferClient.BufferUncertain uncertain) {
                String message = uncertain.getMessage();
                handler.post(() -> completeBufferCancelUncertain(id, message));
            } catch (BufferClient.BufferException error) {
                String message = error.getMessage();
                handler.post(() -> completeBufferCancel(id, message));
            } catch (Exception error) {
                handler.post(() -> completeBufferCancel(id, "Could not reach Buffer to cancel this post."));
            }
        }, "CueFrameBufferCancel");
        bufferWorker.start();
    }

    private void completeBufferCancelUncertain(String id, String message) {
        Post post = store.get(id);
        if (post == null || !Post.SCHEDULED.equals(post.state) || !"buffer".equals(post.mode)) {
            finishJob();
            return;
        }
        post.message = "Buffer may or may not have cancelled this post. Tap Sync result to check Buffer before trying Cancel again."
                + (message == null || message.isEmpty() ? "" : " (" + message + ")");
        store.save(post);
        AlarmScheduler.scheduleBufferCheck(this, post, System.currentTimeMillis() + 5000L);
        finishJob();
    }

    private void completeBufferCancel(String id, String error) {
        Post post = store.get(id);
        if (post == null || !Post.SCHEDULED.equals(post.state) || !"buffer".equals(post.mode)) {
            finishJob();
            return;
        }
        if (error != null) {
            post.message = "Couldn't cancel this post in Buffer: " + error
                    + " It is still scheduled there. Try Cancel again after checking your connection.";
            store.save(post);
            finishJob();
            return;
        }
        AlarmScheduler.cancel(this, id);
        NotificationHelper.cancelBufferScheduled(this, post);
        post.state = Post.DRAFT;
        post.dueAt = 0;
        post.progress = 0;
        post.attempts = 0;
        post.queueManaged = false;
        post.bufferAssetId = "";
        post.bufferRemoteId = "";
        post.bufferOrgId = "";
        post.bufferChannelId = "";
        post.remoteStatus = "";
        post.remoteChecks = 0;
        post.message = "";
        store.save(post);
        finishJob();
    }

    // ── Local automatic path ────────────────────────────────────────────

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
                    // Buffer-style worker safety: only a failure before the irreversible Post
                    // click is retried, with a growing delay. Nothing was published.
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
        bufferWorker = null;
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
        if (bufferWorker != null) {
            bufferWorker.interrupt();
            bufferWorker = null;
        }
        localQueue.clear();
        stageQueue.clear();
        syncQueue.clear();
        cancelQueue.clear();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
