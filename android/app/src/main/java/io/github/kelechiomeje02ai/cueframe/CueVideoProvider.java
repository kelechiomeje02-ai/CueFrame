package io.github.kelechiomeje02ai.cueframe;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.regex.Pattern;

/** Read-only content:// access to CueFrame's copied videos, specifically for grantable share intents. */
public class CueVideoProvider extends ContentProvider {
    private static final Pattern VIDEO_ID = Pattern.compile("^[a-f0-9-]{36}$");

    public static Uri uriFor(Context context, String videoId) {
        return new Uri.Builder()
                .scheme("content")
                .authority(context.getPackageName() + ".files")
                .appendPath("video")
                .appendPath(videoId)
                .build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    private Post postFor(Uri uri) {
        String id = uri.getLastPathSegment();
        if (id == null || !VIDEO_ID.matcher(id).matches()) return null;
        Context context = getContext();
        if (context == null) return null;
        return new PostStore(context).findByVideoId(id);
    }

    @Override
    public String getType(Uri uri) {
        Post post = postFor(uri);
        return post == null || post.mime == null || !post.mime.startsWith("video/") ? "video/*" : post.mime;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        Post post = postFor(uri);
        if (post == null) return null;
        Context context = getContext();
        if (context == null) return null;
        File file = new File(new PostStore(context).videosDir(), post.videoId);
        String[] columns = projection == null
                ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}
                : projection;
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        Object[] row = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) row[i] = post.videoName;
            else if (OpenableColumns.SIZE.equals(columns[i])) row[i] = file.length();
            else row[i] = null;
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("CueFrame videos are read-only.");
        Post post = postFor(uri);
        Context context = getContext();
        if (post == null || context == null) throw new FileNotFoundException("Unknown video.");
        File dir = new PostStore(context).videosDir();
        File file = new File(dir, post.videoId);
        try {
            if (!file.getCanonicalPath().startsWith(dir.getCanonicalPath() + File.separator)) {
                throw new FileNotFoundException("Unknown video.");
            }
        } catch (java.io.IOException error) {
            throw new FileNotFoundException("Unknown video.");
        }
        if (!file.isFile()) throw new FileNotFoundException("The saved video is missing.");
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }
}
