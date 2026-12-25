package io.github.kelechiomeje02ai.cueframe;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Fires at the scheduled time and puts CueFrame's cue in the notification shade. */
public class ReminderReceiver extends BroadcastReceiver {
    static final long GRACE_MS = 5 * 60 * 1000L;

    @Override
    public void onReceive(Context context, Intent intent) {
        String id = intent == null ? null : intent.getStringExtra(AlarmScheduler.EXTRA_POST_ID);
        if (id == null) return;
        PostStore store = new PostStore(context);
        Post post = store.get(id);
        if (post == null || !Post.SCHEDULED.equals(post.state)) return;
        cueOrMiss(context, store, post);
    }

    /** Move a scheduled post to Due, or to Missed when the moment has already passed. */
    static void cueOrMiss(Context context, PostStore store, Post post) {
        long now = System.currentTimeMillis();
        if (now > post.dueAt + GRACE_MS) {
            post.state = Post.MISSED;
            store.save(post);
            NotificationHelper.notifyMissed(context, post);
        } else {
            post.state = Post.DUE;
            store.save(post);
            NotificationHelper.notifyCue(context, post);
        }
    }
}
