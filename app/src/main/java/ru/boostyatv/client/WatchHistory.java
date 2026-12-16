package ru.boostyatv.client;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

final class WatchHistory {
    private static final String PENDING = ".pending";
    private static final String EXTERNAL = ".external";
    private static final String ORDER = "order";
    private static final String RECENT_POSTS = "recent_posts";
    private static final int MAX_RECENT_POSTS = 50;
    private static final int MAX_ENTRIES = 500;
    private static final Object LOCK = new Object();
    record Pending(String id, long position) {}
    record Order(List<String> ids, List<String> evicted) {}
    record RecentPost(String slug, String id, String title, String author,
                      String cover, String videoId, long durationMs) {
        RecentPost(String slug, String id, String title, String author) {
            this(slug, id, title, author, "", "", 0L);
        }
    }

    static Order nextOrder(String raw, String id, int limit) {
        List<String> ids = new ArrayList<>();
        if (!raw.isEmpty()) java.util.Collections.addAll(ids, raw.split(","));
        ids.removeIf(id::equals);
        ids.add(id);
        List<String> evicted = new ArrayList<>();
        while (ids.size() > limit) evicted.add(ids.remove(0));
        return new Order(ids, evicted);
    }

    record Progress(long position, long duration) {
        long resume() { return duration > 0 && position >= duration - 1000 ? 0 : position; }

        int percentage() {
            if (duration <= 0 || position <= 0) return 0;
            return Math.max(1, (int) Math.min(100, position * 100.0 / duration));
        }
    }

    private final SharedPreferences preferences;

    WatchHistory(Context context) {
        preferences = context.getSharedPreferences("watch_progress", Context.MODE_PRIVATE);
    }

    Progress get(Post.Block video) {
        if (video.videoId().isEmpty()) return new Progress(video.positionMs(), video.durationMs());
        return new Progress(preferences.getLong(video.videoId() + ".position", video.positionMs()),
            preferences.getLong(video.videoId() + ".duration", video.durationMs()));
    }

    Progress progressForVideo(String videoId, long fallbackDuration) {
        if (videoId == null || videoId.isEmpty()) return new Progress(0L, fallbackDuration);
        return new Progress(preferences.getLong(videoId + ".position", 0L),
            preferences.getLong(videoId + ".duration", fallbackDuration));
    }

    List<RecentPost> recentPosts() {
        List<RecentPost> result = new ArrayList<>();
        try {
            JSONArray items = new JSONArray(preferences.getString(RECENT_POSTS, "[]"));
            for (int i = 0; i < items.length(); i++) {
                JSONArray item = items.optJSONArray(i);
                if (item == null || item.optString(0).isEmpty() || item.optString(1).isEmpty()) continue;
                result.add(new RecentPost(item.optString(0), item.optString(1),
                    item.optString(2), item.optString(3),
                    item.optString(4, ""), item.optString(5, ""), item.optLong(6, 0L)));
            }
        } catch (org.json.JSONException ignored) {
            // A damaged history index does not affect saved playback positions.
        }
        return result;
    }

    void remember(Post post, Post.Block video) {
        if (post.slug().isEmpty() || post.id().isEmpty()) return;
        synchronized (LOCK) {
            List<RecentPost> posts = recentPosts();
            posts.removeIf(item -> item.slug().equals(post.slug()) && item.id().equals(post.id()));
            posts.add(0, new RecentPost(post.slug(), post.id(), post.title(), post.author(),
                video.image().isEmpty() ? post.cover() : video.image(), video.videoId(), video.durationMs()));
            JSONArray rows = new JSONArray();
            for (RecentPost item : posts.subList(0, Math.min(posts.size(), MAX_RECENT_POSTS))) {
                rows.put(new JSONArray().put(item.slug()).put(item.id()).put(item.title()).put(item.author())
                    .put(item.cover()).put(item.videoId()).put(item.durationMs()));
            }
            preferences.edit().putString(RECENT_POSTS, rows.toString()).apply();
        }
    }

    void save(Post.Block video, long position, long duration) {
        if (video.videoId().isEmpty()) return;
        synchronized (LOCK) {
            SharedPreferences.Editor editor = preferences.edit();
            touch(editor, video.videoId());
            editor.remove(video.videoId() + EXTERNAL)
                .putLong(video.videoId() + ".position", position)
                .putLong(video.videoId() + ".duration", duration)
                .putLong(video.videoId() + PENDING, position).apply();
        }
    }

    void registerExternal(String id, String nonce) {
        if (id.isEmpty()) return;
        synchronized (LOCK) {
            preferences.edit().putString(id + EXTERNAL, nonce).apply();
        }
    }

    void saveExternal(String id, String nonce, Progress progress) {
        synchronized (LOCK) {
            if (nonce == null || nonce.isEmpty() || !nonce.equals(preferences.getString(id + EXTERNAL, ""))) return;
            SharedPreferences.Editor editor = preferences.edit();
            touch(editor, id);
            editor.putLong(id + ".position", progress.position())
                .putLong(id + ".duration", progress.duration())
                .putLong(id + PENDING, progress.position()).apply();
        }
    }

    private void touch(SharedPreferences.Editor editor, String id) {
        String raw = preferences.getString(ORDER, "");
        if (raw.equals(id) || raw.endsWith("," + id)) return;
        Order order = nextOrder(raw, id, MAX_ENTRIES);
        editor.putString(ORDER, String.join(",", order.ids()));
        for (String old : order.evicted()) {
            editor.remove(old + ".position").remove(old + ".duration")
                .remove(old + PENDING).remove(old + EXTERNAL);
        }
    }

    void listen(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.registerOnSharedPreferenceChangeListener(listener);
    }

    void stopListening(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.unregisterOnSharedPreferenceChangeListener(listener);
    }

    List<Pending> pending() {
        List<Pending> result = new ArrayList<>();
        preferences.getAll().forEach((key, value) -> {
            if (key.endsWith(PENDING) && value instanceof Long position) {
                result.add(new Pending(key.substring(0, key.length() - PENDING.length()), position));
            }
        });
        return result;
    }

    void confirmSync(Pending sent) {
        synchronized (LOCK) {
            String key = sent.id() + PENDING;
            if (preferences.getLong(key, -1) == sent.position()) preferences.edit().remove(key).apply();
        }
    }

    void clear() {
        synchronized (LOCK) {
            preferences.edit().clear().apply();
        }
    }
}
