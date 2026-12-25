package io.github.kelechiomeje02ai.cueframe;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Small local queue persisted in SharedPreferences. No network, no account. */
public final class PostStore {
    private static final String TAG = "CueFrame";
    private static final String PREFS = "cueframe_queue";
    private static final String KEY = "posts_v1";
    private static final String TAGS_KEY = "tag_people_v1";
    private static final int MAX_TAGS = 100;
    private static final Pattern TAG_PATTERN = Pattern.compile("^[A-Za-z0-9._]{2,24}$");
    private static final Object LOCK = new Object();

    private final Context context;
    private final SharedPreferences prefs;

    public PostStore(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public File videosDir() {
        File dir = new File(context.getFilesDir(), "videos");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    private List<Post> load() {
        List<Post> posts = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs.getString(KEY, "[]"));
            for (int i = 0; i < array.length(); i++) {
                posts.add(Post.fromJson(array.getJSONObject(i)));
            }
        } catch (JSONException e) {
            Log.w(TAG, "Could not read the local queue", e);
        }
        return posts;
    }

    private void write(List<Post> posts) {
        JSONArray array = new JSONArray();
        for (Post p : posts) array.put(p.toJson());
        prefs.edit().putString(KEY, array.toString()).commit();
    }

    public List<Post> all() {
        synchronized (LOCK) {
            return load();
        }
    }

    public Post get(String id) {
        if (id == null) return null;
        synchronized (LOCK) {
            for (Post p : load()) if (id.equals(p.id)) return p;
            return null;
        }
    }

    public Post findByVideoId(String videoId) {
        if (videoId == null) return null;
        synchronized (LOCK) {
            for (Post p : load()) if (videoId.equals(p.videoId)) return p;
            return null;
        }
    }

    public void save(Post post) {
        synchronized (LOCK) {
            List<Post> posts = load();
            boolean replaced = false;
            for (int i = 0; i < posts.size(); i++) {
                if (posts.get(i).id.equals(post.id)) {
                    posts.set(i, post);
                    replaced = true;
                    break;
                }
            }
            if (!replaced) posts.add(0, post);
            write(posts);
        }
    }

    public Post remove(String id) {
        synchronized (LOCK) {
            List<Post> posts = load();
            Post removed = null;
            for (int i = posts.size() - 1; i >= 0; i--) {
                if (posts.get(i).id.equals(id)) {
                    removed = posts.remove(i);
                    break;
                }
            }
            if (removed != null) write(posts);
            return removed;
        }
    }

    /** Normalize a typed username: strip a leading @ and accept TikTok-safe handle characters. */
    public static String cleanTag(String raw) {
        if (raw == null) return null;
        String handle = raw.trim();
        while (handle.startsWith("@")) handle = handle.substring(1);
        if (!TAG_PATTERN.matcher(handle).matches()) return null;
        return handle;
    }

    private static List<String> normalizeTags(Iterable<String> raw) {
        List<String> out = new ArrayList<>();
        for (String item : raw) {
            String handle = cleanTag(item);
            if (handle == null) continue;
            boolean duplicate = false;
            for (String existing : out) {
                if (existing.equalsIgnoreCase(handle)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate && out.size() < MAX_TAGS) out.add(handle);
        }
        return out;
    }

    /** The people the user chose for AI Tag. Stored only on this phone. */
    public List<String> tags() {
        List<String> raw = new ArrayList<>();
        synchronized (LOCK) {
            try {
                JSONArray array = new JSONArray(prefs.getString(TAGS_KEY, "[]"));
                for (int i = 0; i < array.length(); i++) raw.add(array.optString(i, ""));
            } catch (JSONException e) {
                Log.w(TAG, "Could not read the local tag list", e);
            }
        }
        return normalizeTags(raw);
    }

    public List<String> saveTags(List<String> proposed) {
        List<String> clean = normalizeTags(proposed);
        JSONArray array = new JSONArray();
        for (String handle : clean) array.put(handle);
        synchronized (LOCK) {
            prefs.edit().putString(TAGS_KEY, array.toString()).commit();
        }
        return clean;
    }

    /** A post left mid-upload by a killed process has an unknown result on TikTok. */
    public void recoverInterrupted() {
        synchronized (LOCK) {
            List<Post> posts = load();
            boolean changed = false;
            for (Post post : posts) {
                if (Post.POSTING.equals(post.state)) {
                    post.state = Post.REVIEW;
                    post.message = "CueFrame stopped while posting this video. Check your TikTok profile before trying again.";
                    changed = true;
                }
            }
            if (changed) write(posts);
        }
    }

    /** Delete copied videos no longer referenced by a queue entry or an in-progress pick. */
    public void cleanupVideos(Set<String> pendingIds) {
        Set<String> keep = new HashSet<>();
        if (pendingIds != null) keep.addAll(pendingIds);
        for (Post p : all()) if (!p.videoId.isEmpty()) keep.add(p.videoId);
        File[] files = videosDir().listFiles();
        if (files == null) return;
        for (File file : files) {
            if (!keep.contains(file.getName())) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
            if (file.getName().endsWith(".tmp")) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
    }
}
