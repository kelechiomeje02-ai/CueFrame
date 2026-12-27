package io.github.kelechiomeje02ai.cueframe;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Alarms do not survive a reboot or app update, so put the scheduled ones back. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        PostStore store = new PostStore(context);
        long now = System.currentTimeMillis();
        // A reboot killed any in-flight upload. Resolve those honestly before re-arming work.
        store.recoverInterrupted();
        for (Post post : store.all()) {
            if (!Post.SCHEDULED.equals(post.state)) continue;
            if (post.dueAt > now + 15000L) {
                AlarmScheduler.schedule(context, post);
            } else {
                ReminderReceiver.cueOrMiss(context, store, post);
            }
        }
        AutoPostService.reconcile(context);
    }
}
