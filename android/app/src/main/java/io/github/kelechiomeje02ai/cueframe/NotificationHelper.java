package io.github.kelechiomeje02ai.cueframe;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

/** Builds the local cue notification. No push service, no network. */
public final class NotificationHelper {
    static final String CHANNEL_ID = "cue_reminders";

    private NotificationHelper() {}

    public static void ensureChannel(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "Post cues", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("Reminders when a scheduled CueFrame post is due.");
        channel.enableVibration(true);
        manager.createNotificationChannel(channel);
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
}
