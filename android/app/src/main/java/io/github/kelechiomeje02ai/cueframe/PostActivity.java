package io.github.kelechiomeje02ai.cueframe;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/** Opened from the due notification (or "Open TikTok") to hand the prepared post to TikTok. */
public class PostActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String id = getIntent().getStringExtra(AlarmScheduler.EXTRA_POST_ID);
        PostStore store = new PostStore(this);
        Post post = store.get(id);
        if (post == null || post.videoId.isEmpty()) {
            finish();
            return;
        }

        String error = TikTokShare.open(this, post);
        if (error != null) {
            // A manual "Open TikTok now" attempt must not silently cancel a future alarm.
            // If this was the due notification, keep the entry visible as Ready to post instead
            // of rescheduling a time that has already passed (which would loop the alarm).
            if (Post.SCHEDULED.equals(post.state)) {
                if (post.dueAt > System.currentTimeMillis() + 1000L) {
                    AlarmScheduler.schedule(this, post);
                } else {
                    post.state = Post.DUE;
                    store.save(post);
                }
            }
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("Couldn't open TikTok")
                    .setMessage(error)
                    .setPositiveButton("OK", (dialog, which) -> {
                        Intent main = new Intent(this, MainActivity.class)
                                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        startActivity(main);
                        finish();
                    })
                    .setOnCancelListener(dialog -> finish())
                    .show();
            return;
        }

        AlarmScheduler.cancel(this, post.id);
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null && post.caption != null && !post.caption.isEmpty()) {
            clipboard.setPrimaryClip(ClipData.newPlainText("TikTok caption", post.caption));
        }
        if (!Post.SENT.equals(post.state)) {
            post.state = Post.SENT;
            post.sentAt = System.currentTimeMillis();
            store.save(post);
        }
        Toast.makeText(this, "Caption copied. Tap Post in TikTok to publish.", Toast.LENGTH_LONG).show();
        finish();
    }
}
