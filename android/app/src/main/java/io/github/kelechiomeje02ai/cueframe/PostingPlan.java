package io.github.kelechiomeje02ai.cueframe;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Reusable weekly posting times, modelled on Buffer's posting schedule. A slot repeats every
 * week and holds one post. "Next slot" fills the earliest open time; custom dates stay fixed.
 */
public final class PostingPlan {
    public static final int MAX_SLOTS = 50;
    private static final int SEARCH_DAYS = 370;

    public static final class Slot {
        /** Calendar day of week: 0 = Sunday … 6 = Saturday. */
        public final int day;
        /** Minutes after local midnight, 0..1439. */
        public final int minutes;

        public Slot(int day, int minutes) {
            this.day = Math.max(0, Math.min(6, day));
            this.minutes = Math.max(0, Math.min(1439, minutes));
        }
    }

    private PostingPlan() {}

    /** Read, validate, de-duplicate and sort slots from storage or the composer. */
    public static List<Slot> normalize(JSONArray raw) {
        List<Slot> slots = new ArrayList<>();
        if (raw == null) return slots;
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < raw.length() && slots.size() < MAX_SLOTS; i++) {
            JSONObject item = raw.optJSONObject(i);
            if (item == null) continue;
            int day = item.optInt("day", -1);
            int minutes = item.optInt("minutes", -1);
            if (day < 0 || day > 6 || minutes < 0 || minutes > 1439) continue;
            if (seen.add(day * 1440 + minutes)) slots.add(new Slot(day, minutes));
        }
        Collections.sort(slots, new Comparator<Slot>() {
            @Override
            public int compare(Slot a, Slot b) {
                if (a.day != b.day) return a.day - b.day;
                return a.minutes - b.minutes;
            }
        });
        return slots;
    }

    public static List<Slot> parse(String json) {
        try {
            return normalize(new JSONArray(json == null || json.isEmpty() ? "[]" : json));
        } catch (JSONException error) {
            return new ArrayList<>();
        }
    }

    public static JSONArray toJson(List<Slot> slots) {
        JSONArray array = new JSONArray();
        for (Slot slot : slots) {
            JSONObject item = new JSONObject();
            try {
                item.put("day", slot.day);
                item.put("minutes", slot.minutes);
            } catch (JSONException ignored) {}
            array.put(item);
        }
        return array;
    }

    private static boolean holdsASlot(Post post) {
        return Post.SCHEDULED.equals(post.state) || Post.STAGING.equals(post.state)
                || Post.POSTING.equals(post.state) || Post.DUE.equals(post.state);
    }

    /**
     * Earliest recurring slot at or after now + lead that is not occupied by an active post.
     * Slots repeat weekly in the phone's local timezone, including daylight-saving changes.
     *
     * @return epoch milliseconds, or 0 when the plan has no slots (or no free slot in a year).
     */
    public static long nextAvailable(List<Slot> slots, List<Post> posts, long now,
                                     long leadMs, String excludeId) {
        if (slots == null || slots.isEmpty()) return 0;
        long earliest = now + Math.max(0, leadMs);
        Set<Long> occupied = new HashSet<>();
        if (posts != null) {
            for (Post post : posts) {
                if (post == null || post.dueAt <= 0 || !holdsASlot(post)) continue;
                if (excludeId != null && excludeId.equals(post.id)) continue;
                // Slot resolution is one minute. Two posts never share the same minute.
                occupied.add(post.dueAt / 60000L);
            }
        }
        Calendar local = Calendar.getInstance();
        local.setTimeInMillis(earliest);
        for (int offset = 0; offset < SEARCH_DAYS; offset++) {
            Calendar day = (Calendar) local.clone();
            day.add(Calendar.DAY_OF_YEAR, offset);
            int weekday = day.get(Calendar.DAY_OF_WEEK) - 1;
            for (Slot slot : slots) {
                if (slot.day != weekday) continue;
                Calendar candidate = Calendar.getInstance();
                candidate.clear();
                candidate.set(day.get(Calendar.YEAR), day.get(Calendar.MONTH),
                        day.get(Calendar.DAY_OF_MONTH), slot.minutes / 60, slot.minutes % 60, 0);
                long at = candidate.getTimeInMillis();
                if (at < earliest) continue;
                if (!occupied.contains(at / 60000L)) return at;
            }
        }
        return 0;
    }
}
