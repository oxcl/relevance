package relevance.feed;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Settings and the decisions, in the app's private storage. */
final class Store {
    /** More than X keeps of a feed when it starts, so that no post is paid for twice. */
    private static final int MAX = 800;
    static volatile Context context;
    private static volatile SharedPreferences prefs;
    private static File file;
    private static final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();
    private static final ScheduledExecutorService disk = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "feed-filter-disk");
        t.setDaemon(true);
        return t;
    });
    private static boolean saving;

    private Store() {
    }

    /** X loads the feed before its first screen exists, so the filter can't wait for one. */
    static boolean ready() {
        if (prefs != null) return true;
        try {
            Application app = (Application) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
            if (app != null) init(app);
        } catch (ReflectiveOperationException e) {
            Log.w(FeedFilter.TAG, "too early", e);
        }
        return prefs != null;
    }

    static synchronized void init(Context c) {
        if (prefs != null) return;
        Context app = c.getApplicationContext();
        context = app != null ? app : c;
        SharedPreferences p = context.getSharedPreferences("relevance_feed_filter", Context.MODE_PRIVATE);
        file = new File(context.getFilesDir(), "relevance_feed_filter.json");
        if (file.exists()) try {
            JSONArray a = new JSONArray(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) {
                Entry e = Entry.of(a.getJSONObject(i));
                entries.put(e.id, e);
            }
        } catch (IOException | JSONException e) {
            entries.clear();
        }
        prefs = p;
    }

    private static String get(String key) {
        SharedPreferences p = prefs;
        return p == null ? "" : p.getString(key, "").trim();
    }

    static String key() {
        return get("openrouter");
    }

    static String show() {
        return get("show");
    }

    static String hide() {
        return get("hide");
    }

    static boolean described() {
        return !show().isEmpty() || !hide().isEmpty();
    }

    /** Decisions made with other descriptions don't count anymore. */
    static String rules() {
        return Integer.toHexString((show() + "\n\0" + hide()).hashCode());
    }

    static boolean connected() {
        return !key().isEmpty();
    }

    /** Only filters once everything it needs is there. */
    static boolean on() {
        return ready() && prefs.getBoolean("enabled", false) && connected() && described();
    }

    static boolean seen() {
        return prefs.getBoolean("seen", false);
    }

    static void set(String key, String value) {
        prefs.edit().putString(key, value.trim()).apply();
    }

    static void set(String key, boolean value) {
        prefs.edit().putBoolean(key, value).apply();
    }

    /** Newest first. */
    static synchronized List<Entry> entries() {
        List<Entry> all = new ArrayList<>(entries.values());
        java.util.Collections.reverse(all);
        return all;
    }

    /** True: show it. False: hide it. Null: it has to be decided. */
    static synchronized Boolean known(String id, String rules) {
        Entry e = entries.get(id);
        if (e == null || e.verdict == Entry.OPEN || !(e.byUser || e.rules.equals(rules))) return null;
        return e.verdict == Entry.SHOWN;
    }

    static synchronized void record(Entry e) {
        Entry old = entries.get(e.id);
        if (old != null && old.byUser) return; // the user was faster
        entries.remove(e.id);
        entries.put(e.id, e);
        Iterator<Entry> oldest = entries.values().iterator();
        for (int n = entries.size() - MAX; n > 0; n--) {
            oldest.next();
            oldest.remove();
        }
        save();
    }

    static synchronized void override(String id, boolean show) {
        Entry e = entries.get(id);
        if (e == null) return;
        e.verdict = show ? Entry.SHOWN : Entry.HIDDEN;
        e.byUser = true;
        e.problem = null;
        save();
    }

    static synchronized void clear() {
        entries.clear();
        save();
    }

    /** A page brings dozens of decisions within seconds; they are written together. */
    private static void save() {
        if (saving) return;
        saving = true;
        disk.schedule(() -> {
            JSONArray a = new JSONArray();
            synchronized (Store.class) {
                saving = false;
                try {
                    for (Entry e : entries.values()) a.put(e.json());
                } catch (JSONException e) {
                    Log.w(FeedFilter.TAG, e);
                    return;
                }
            }
            File next = new File(file.getPath() + ".new");
            try (FileOutputStream out = new FileOutputStream(next)) {
                out.write(a.toString().getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                Log.w(FeedFilter.TAG, e);
                return;
            }
            if (!next.renameTo(file)) Log.w(FeedFilter.TAG, "decisions were not saved");
        }, 1, TimeUnit.SECONDS);
    }
}
