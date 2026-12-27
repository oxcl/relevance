package relevance.history;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;

/** Settings and the list of decisions, in the app's private storage. */
final class Store {
    private static final int MAX = 200;
    static volatile Context context;
    private static SharedPreferences prefs;
    private static final List<Entry> entries = new ArrayList<>();

    private Store() {
    }

    static synchronized void init(Context c) {
        if (prefs != null) return;
        context = c.getApplicationContext();
        SharedPreferences p = context.getSharedPreferences("relevance_history_filter", Context.MODE_PRIVATE);
        try {
            JSONArray a = new JSONArray(p.getString("log", "[]"));
            for (int i = 0; i < a.length(); i++) entries.add(Entry.of(a.getJSONObject(i)));
        } catch (JSONException e) {
            entries.clear();
        }
        prefs = p;
    }

    private static String get(String key) {
        SharedPreferences p = prefs;
        return p == null ? "" : p.getString(key, "").trim();
    }

    static String account() {
        return get("account");
    }

    static String token() {
        return get("token");
    }

    static String rule() {
        return get("rule");
    }

    static boolean connected() {
        return !account().isEmpty() && !token().isEmpty();
    }

    static boolean enabled() {
        return prefs != null && prefs.getBoolean("enabled", false);
    }

    /** Only filters once everything it needs is there. */
    static boolean on() {
        return enabled() && connected() && !rule().isEmpty();
    }

    static boolean notes() {
        return prefs != null && prefs.getBoolean("notes", true);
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

    static void connect(String account, String token) {
        prefs.edit().putString("account", account).putString("token", token).apply();
    }

    static synchronized List<Entry> entries() {
        return new ArrayList<>(entries);
    }

    /** What was decided before with the same description, or by the user. Null if it has to be decided. */
    static synchronized Boolean known(String id) {
        String rule = rule();
        for (Entry e : entries)
            if (e.id.equals(id) && e.verdict != Entry.OPEN && (e.byUser || e.rule.equals(rule))) return e.verdict == Entry.KEPT;
        return null;
    }

    static synchronized void record(Entry e, String rule) {
        e.rule = rule;
        for (int i = entries.size() - 1; i >= 0; i--) if (entries.get(i).id.equals(e.id)) {
            Entry old = entries.remove(i);
            // asked again without a connection: the title is still known
            if (e.title.isEmpty()) {
                e.title = old.title;
                e.channel = old.channel;
            }
        }
        entries.add(0, e);
        while (entries.size() > MAX) entries.remove(entries.size() - 1);
        save();
    }

    static synchronized void override(String id) {
        for (Entry e : entries)
            if (e.id.equals(id)) {
                e.verdict = Entry.KEPT;
                e.byUser = true;
                e.problem = null;
            }
        save();
    }

    static synchronized void clear() {
        entries.clear();
        save();
    }

    private static void save() {
        JSONArray a = new JSONArray();
        try {
            for (Entry e : entries) a.put(e.json());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        prefs.edit().putString("log", a.toString()).apply();
    }
}
