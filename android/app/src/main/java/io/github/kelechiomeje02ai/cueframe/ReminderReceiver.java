package io.github.kelechiomeje02ai.cueframe;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Fires at the scheduled time (and its watchdog) and starts the automatic poster. */
public class ReminderReceiver extends BroadcastReceiver {
    /** An alarm delayed by up to an hour still posts rather than being thrown away. */
    static final long GRACE_MS = 60 * 60 * 1000L;

    @Override
    public void onReceive(Context context, Intent intent) {
        String id = intent == null ? null : intent.getStringExtra(AlarmScheduler.EXTRA_POST_ID);
        if (id == null) return;
        PostStore store = new PostStore(context);
        Post post = store.get(id);
        if (post == null || !Post.SCHEDULED.equals(post.state)) return;
        if (intent.getBooleanExtra("cueframe_buffer_check", false)) {
            // Buffer Cloud publishes independently. This alarm only refreshes the local card.
            if ("buffer".equals(post.mode) && !post.bufferRemoteId.isEmpty()) {
                AutoPostService.syncBuffer(context, post.id);
            }
            return;
        }
        cueOrMiss(context, store, post);
    }

    /**
     * At the scheduled moment (or when a delayed alarm/watchdog arrives), start the automatic
     * TikTok Studio poster in its foreground service. Only a delay of more than an hour is
     * treated as missed. If Android refuses the service start, fall back to the manual cue.
     */
    static void cueOrMiss(Context context, PostStore store, Post post) {
        long now = System.currentTimeMillis();
        if (now > post.dueAt + GRACE_MS) {
            post.state = Post.MISSED;
            store.save(post);
            NotificationHelper.notifyMissed(context, post);
        } else if ("notify".equals(post.mode)) {
            // Buffer-style "Notify me": prepare the phone's share sheet and let the person
            // finish in TikTok, with the app's own native audio/poll controls available.
            post.state = Post.DUE;
            post.message = "Time to finish this post in TikTok.";
            store.save(post);
            NotificationHelper.notifyCue(context, post);
        } else if ("buffer".equals(post.mode)) {
            // Publish happens on Buffer's servers; a failed local status check is harmless.
            AutoPostService.syncBuffer(context, post.id);
        } else if (!AutoPostService.postNow(context, post.id)) {
            // Fallback only: open TikTok with the video and caption ready for a final tap.
            post.state = Post.DUE;
            store.save(post);
            NotificationHelper.notifyCue(context, post);
        }
    }
}
