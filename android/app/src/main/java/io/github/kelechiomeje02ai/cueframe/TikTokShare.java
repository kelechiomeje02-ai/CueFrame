package io.github.kelechiomeje02ai.cueframe;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;

import java.io.File;

/** Hands a prepared video and caption to the installed TikTok app via Android's share intent. */
public final class TikTokShare {
    private static final String[] TIKTOK_PACKAGES = {
            "com.zhiliaoapp.musically",      // TikTok
            "com.zhiliaoapp.musically.go",   // TikTok Lite
            "com.ss.android.ugc.trill"       // older TikTok package
    };

    private TikTokShare() {}

    public static boolean isInstalled(Context context) {
        PackageManager pm = context.getPackageManager();
        for (String pkg : TIKTOK_PACKAGES) {
            try {
                pm.getPackageInfo(pkg, 0);
                return true;
            } catch (PackageManager.NameNotFoundException ignored) {
                // try the next package name
            }
        }
        return false;
    }

    private static String findTikTok(Context context, Intent send) {
        PackageManager pm = context.getPackageManager();
        for (String pkg : TIKTOK_PACKAGES) {
            send.setPackage(pkg);
            if (send.resolveActivity(pm) != null) return pkg;
        }
        send.setPackage(null);
        return null;
    }

    /**
     * Opens TikTok's editor with the video and caption attached.
     *
     * @return null on success, or a human-readable message when TikTok could not be opened.
     */
    public static String open(Context context, Post post) {
        File file = new File(new PostStore(context).videosDir(), post.videoId);
        if (!file.isFile()) return "The saved video is missing. Edit the post and choose the video again.";
        if (!isInstalled(context)) {
            return "TikTok isn't installed on this phone. Install TikTok from Google Play, then try again.";
        }

        Uri uri = CueVideoProvider.uriFor(context, post.videoId);
        String type = post.mime;
        if (type == null || !type.startsWith("video/")) type = "video/*";

        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType(type);
        send.putExtra(Intent.EXTRA_STREAM, uri);
        if (post.caption != null && !post.caption.isEmpty()) send.putExtra(Intent.EXTRA_TEXT, post.caption);
        send.setClipData(ClipData.newUri(context.getContentResolver(), "CueFrame video", uri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (!(context instanceof android.app.Activity)) {
            send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }

        String pkg = findTikTok(context, send);
        if (pkg == null) {
            return "TikTok is installed but its share screen wasn't found. Update TikTok and try again.";
        }
        try {
            context.startActivity(send);
            return null;
        } catch (Exception error) {
            return "Could not open TikTok. Update TikTok and try again.";
        }
    }
}
