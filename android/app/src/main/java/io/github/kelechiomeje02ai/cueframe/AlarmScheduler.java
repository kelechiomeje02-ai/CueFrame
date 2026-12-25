package io.github.kelechiomeje02ai.cueframe;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Schedules the "time to post" cue with AlarmManager. */
public final class AlarmScheduler {
    static final String ACTION_CUE = "io.github.kelechiomeje02ai.cueframe.action.CUE";
    static final String EXTRA_POST_ID = "post_id";

    private AlarmScheduler() {}

    private static PendingIntent pendingIntent(Context context, String postId, int flags) {
        Intent intent = new Intent(context, ReminderReceiver.class)
                .setAction(ACTION_CUE)
                .putExtra(EXTRA_POST_ID, postId);
        return PendingIntent.getBroadcast(context, postId.hashCode(), intent, flags | PendingIntent.FLAG_IMMUTABLE);
    }

    /** @return true when the alarm is exact, false when Android only allows approximate timing. */
    public static boolean schedule(Context context, Post post) {
        AlarmManager alarmManager = context.getSystemService(AlarmManager.class);
        if (alarmManager == null) return false;
        PendingIntent pending = pendingIntent(context, post.id, PendingIntent.FLAG_UPDATE_CURRENT);
        boolean exact = Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms();
        try {
            if (exact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, post.dueAt, pending);
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, post.dueAt, pending);
            }
        } catch (SecurityException error) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, post.dueAt, pending);
            exact = false;
        }
        return exact;
    }

    public static void cancel(Context context, String postId) {
        if (postId == null) return;
        PendingIntent pending = pendingIntent(context, postId, PendingIntent.FLAG_NO_CREATE);
        if (pending == null) return;
        AlarmManager alarmManager = context.getSystemService(AlarmManager.class);
        if (alarmManager != null) alarmManager.cancel(pending);
        pending.cancel();
    }
}
