package io.github.kelechiomeje02ai.cueframe;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Schedules scheduled posts with AlarmManager. Exact deliveries use setAlarmClock(), which
 * Android treats as a user-visible alarm and does not defer in Doze/OEM low-power modes. A
 * 30-second watchdog retries delivery if the first alarm was dropped; the receiver ignores the
 * watchdog when the post has already moved past Scheduled.
 */
public final class AlarmScheduler {
    static final String ACTION_CUE = "io.github.kelechiomeje02ai.cueframe.action.CUE";
    static final String EXTRA_POST_ID = "post_id";
    private static final int WATCHDOG_DELAY_MS = 30_000;
    private static final int WATCHDOG_XOR = 0x5F3A91;
    private static final int BUFFER_CHECK_XOR = 0x4C2B77;

    private AlarmScheduler() {}

    private static PendingIntent pendingIntent(Context context, String postId, int requestCode,
                                               boolean watchdog, int flags) {
        Intent intent = new Intent(context, ReminderReceiver.class)
                .setAction(ACTION_CUE)
                .putExtra(EXTRA_POST_ID, postId);
        if (watchdog) intent.putExtra("cueframe_watchdog", true);
        return PendingIntent.getBroadcast(context, requestCode, intent,
                flags | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent showIntent(Context context) {
        Intent intent = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** @return true when the alarm is exact, false when Android only allows approximate timing. */
    public static boolean schedule(Context context, Post post) {
        AlarmManager alarmManager = context.getSystemService(AlarmManager.class);
        if (alarmManager == null) return false;
        int mainCode = post.id.hashCode();
        PendingIntent pending = pendingIntent(context, post.id, mainCode, false,
                PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent watchdog = pendingIntent(context, post.id, mainCode ^ WATCHDOG_XOR, true,
                PendingIntent.FLAG_UPDATE_CURRENT);
        boolean exact = Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms();
        try {
            if (exact) {
                try {
                    // Alarm-clock alarms are never adjusted and are delivered through Doze.
                    alarmManager.setAlarmClock(
                            new AlarmManager.AlarmClockInfo(post.dueAt, showIntent(context)), pending);
                } catch (Exception clockError) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, post.dueAt, pending);
                }
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, post.dueAt, pending);
            }
        } catch (SecurityException error) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, post.dueAt, pending);
            exact = false;
        }
        try {
            long retryAt = post.dueAt + WATCHDOG_DELAY_MS;
            if (exact) alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, retryAt, watchdog);
            else alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, retryAt, watchdog);
        } catch (Exception ignored) {
            // The primary alarm is already scheduled; the watchdog is best-effort.
        }
        return exact;
    }

    public static void cancel(Context context, String postId) {
        if (postId == null) return;
        AlarmManager alarmManager = context.getSystemService(AlarmManager.class);
        int mainCode = postId.hashCode();
        int[] codes = {mainCode, mainCode ^ WATCHDOG_XOR, mainCode ^ BUFFER_CHECK_XOR};
        for (int i = 0; i < codes.length; i++) {
            PendingIntent pending;
            if (i == 2) {
                pending = bufferCheckIntent(context, postId, PendingIntent.FLAG_NO_CREATE);
            } else {
                pending = pendingIntent(context, postId, codes[i], i == 1,
                        PendingIntent.FLAG_NO_CREATE);
            }
            if (pending == null) continue;
            if (alarmManager != null) alarmManager.cancel(pending);
            pending.cancel();
        }
    }

    private static PendingIntent bufferCheckIntent(Context context, String postId, int flags) {
        Intent intent = new Intent(context, ReminderReceiver.class)
                .setAction(ACTION_CUE)
                .putExtra(EXTRA_POST_ID, postId)
                .putExtra("cueframe_buffer_check", true);
        return PendingIntent.getBroadcast(context, postId.hashCode() ^ BUFFER_CHECK_XOR, intent,
                flags | PendingIntent.FLAG_IMMUTABLE);
    }

    /**
     * Buffer publishes remotely, so this is only a local status check. It never starts the
     * on-device uploader and is safe to replace or drop when the phone is offline.
     */
    public static void scheduleBufferCheck(Context context, Post post, long when) {
        AlarmManager alarmManager = context.getSystemService(AlarmManager.class);
        if (alarmManager == null || post == null || post.id == null) return;
        PendingIntent pending = bufferCheckIntent(context, post.id, PendingIntent.FLAG_UPDATE_CURRENT);
        try {
            boolean exact = Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms();
            if (exact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pending);
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pending);
            }
        } catch (SecurityException error) {
            try {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pending);
            } catch (Exception ignored) {}
        }
    }
}
