package io.github.kelechiomeje02ai.cueframe;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

/** Builds local notifications for cueing, background posting and its result. */
public final class NotificationHelper {
    static final String CHANNEL_ID = "cue_reminders";
    static final String PROGRESS_CHANNEL_ID = "cue_progress";

    private NotificationHelper() {}

    public static void ensureChannel(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Post cues", NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Reminders and results for scheduled CueFrame posts.");
            channel.enableVibration(true);
            manager.createNotificationChannel(channel);
        }
        if (manager.getNotificationChannel(PROGRESS_CHANNEL_ID) == null) {
            NotificationChannel progress = new NotificationChannel(
                    PROGRESS_CHANNEL_ID, "Posting status", NotificationManager.IMPORTANCE_LOW);
            progress.setDescription("Shows while CueFrame is uploading a video to TikTok.");
            progress.setShowBadge(false);
            manager.createNotificationChannel(progress);
        }
    }

    public static boolean notificationsAllowed(Context context) {
        if (Build.VERSION.SDK_INT >= 33) {
            return context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        }
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        return manager == null || manager.areNotificationsEnabled();
    }

    private static PendingIntent openPost(Context context, Post post) {
        Intent open = new Intent(context, PostActivity.class)
                .putExtra(AlarmScheduler.EXTRA_POST_ID, post.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(context, post.id.hashCode(), open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static String preview(Post post) {
        String caption = post.caption == null ? "" : post.caption.replace('\n', ' ').trim();
        if (caption.isEmpty()) caption = post.videoName;
        return caption.length() > 900 ? caption.substring(0, 900) + "…" : caption;
    }

    public static void notifyCue(Context context, Post post) {
        ensureChannel(context);
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        PendingIntent open = openPost(context, post);
        String text = preview(post);
        String title = "Time to post on TikTok";
        String big = text + "\n\nTap to open TikTok with your video and caption ready. You tap Post to publish.";
        Notification.Builder builder = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_cue)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(big))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setPriority(Notification.PRIORITY_HIGH)
                .setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE)
                .setAutoCancel(true)
                .setContentIntent(open)
                .setFullScreenIntent(open, true)
                .addAction(R.drawable.ic_stat_cue, "Open TikTok", open);
        try {
            manager.notify(post.id.hashCode(), builder.build());
        } catch (SecurityException ignored) {
            // Notification permission not granted; the app shows a banner explaining this.
        }
    }

    public static void notifyMissed(Context context, Post post) {
        ensureChannel(context);
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        Intent open = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(context, ("open:" + post.id).hashCode(), open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_cue)
                .setContentTitle("CueFrame missed a scheduled post")
                .setContentText("Open CueFrame to pick a new time. Nothing was sent to TikTok.")
                .setStyle(new Notification.BigTextStyle().bigText(
                        "The time passed while the phone was off or busy. Nothing was sent to TikTok. Open CueFrame to reschedule it."))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setPriority(Notification.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(pending);
        try {
            manager.notify(("missed:" + post.id).hashCode(), builder.build());
        } catch (SecurityException ignored) {
            // Notification permission not granted.
        }
    }

    private static PendingIntent openMain(Context context, String action, String url) {
        Intent open;
        if (url != null && !url.isEmpty()) {
            open = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        } else {
            open = new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        }
        return PendingIntent.getActivity(context, (action + ":" + url).hashCode(), open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** The ongoing foreground-service notification shown while the auto-poster is ready/working. */
    public static Notification progressNotification(Context context, String text) {
        ensureChannel(context);
        return new Notification.Builder(context, PROGRESS_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_cue)
                .setContentTitle("CueFrame")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openMain(context, "open-main", ""))
                .build();
    }

    public static void notifyAutoResult(Context context, Post post, boolean success) {
        ensureChannel(context);
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        String title = success ? "Posted to TikTok" : "CueFrame couldn't post";
        String text = success
                ? (post.caption == null || post.caption.isBlank() ? post.videoName : post.caption)
                : (post.message == null || post.message.isBlank()
                    ? "Open CueFrame to see what happened. You can retry from the queue." : post.message);
        PendingIntent open = openMain(context, "result:" + post.id, "");
        Notification.Builder builder = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_cue)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_STATUS)
                .setAutoCancel(true)
                .setContentIntent(open);
        if (success && post.link != null && !post.link.isEmpty()) {
            builder.addAction(R.drawable.ic_stat_cue, "View on TikTok",
                    openMain(context, "view:" + post.id, post.link));
        }
        try {
            manager.notify(post.id.hashCode(), builder.build());
        } catch (SecurityException ignored) {
            // Notification permission not granted.
        }
    }

    /** A Buffer Cloud upload finished and Buffer confirmed the remote schedule. */
    public static void notifyBufferScheduled(Context context, Post post) {
        ensureChannel(context);
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        String time = android.text.format.DateFormat.getTimeFormat(context).format(new java.util.Date(post.dueAt));
        String text = "Upload complete. Buffer will publish this to TikTok at " + time + ".";
        PendingIntent open = openMain(context, "buffer-scheduled:" + post.id, "");
        Notification.Builder builder = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_cue)
                .setContentTitle("Scheduled via Buffer")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_STATUS)
                .setAutoCancel(true)
                .setContentIntent(open);
        try {
            manager.notify(("buffer:" + post.id).hashCode(), builder.build());
        } catch (SecurityException ignored) {}
    }

    public static void cancelBufferScheduled(Context context, Post post) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || post == null || post.id == null) return;
        try {
            manager.cancel(("buffer:" + post.id).hashCode());
        } catch (Exception ignored) {}
    }
}
