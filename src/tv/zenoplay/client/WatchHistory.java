package tv.zenoplay.client;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

final class WatchHistory {
    private static final int LIMIT = 50;
    private final SharedPreferences preferences;

    WatchHistory(SharedPreferences preferences) {
        this.preferences = preferences;
    }

    static final class Entry {
        final ZenoSite.Item item;
        final long watchedMs;
        final long position;

        Entry(ZenoSite.Item item, long watchedMs, long position) {
            this.item = item;
            this.watchedMs = watchedMs;
            this.position = position;
        }
    }

    List<Entry> read() {
        List<Entry> entries = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(preferences.getString("recent", "[]"));
            for (int i = 0; i < Math.min(array.length(), LIMIT); i++) {
                JSONObject row = array.optJSONObject(i);
                if (row == null || (!ZenoSite.siteUrl(row.optString("url")) && !Catalog.external(row.optString("url")))) continue;
                ZenoSite.Item item = new ZenoSite.Item(row.getString("title"), row.getString("url"),
                        row.optString("image"), row.optString("subtitle"));
                entries.add(new Entry(item, Math.max(0, row.optLong("watchedMs")),
                        Math.max(0, row.optLong("position"))));
            }
        } catch (JSONException ignored) {
            // Keep any entries already read.
        }
        return entries;
    }

    void record(ZenoSite.Item item, long extraMs, long position) {
        List<Entry> entries = read();
        long total = extraMs;
        for (int i = 0; i < entries.size(); i++) {
            Entry old = entries.get(i);
            if (old.item.url.equals(item.url)) {
                total += old.watchedMs;
                entries.remove(i);
                break;
            }
        }
        entries.add(0, new Entry(item, total, position));
        JSONArray result = new JSONArray();
        try {
            for (Entry entry : entries.subList(0, Math.min(LIMIT, entries.size()))) {
                result.put(new JSONObject().put("title", entry.item.title).put("url", entry.item.url)
                        .put("image", entry.item.image).put("subtitle", entry.item.subtitle)
                        .put("watchedMs", entry.watchedMs).put("position", entry.position));
            }
            preferences.edit().putString("recent", result.toString()).apply();
        } catch (JSONException failure) {
            android.util.Log.w("ZenoPlay", "Watch history could not be saved", failure);
        }
    }
}
