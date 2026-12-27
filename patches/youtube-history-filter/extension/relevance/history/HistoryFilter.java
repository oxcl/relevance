package relevance.history;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Stands between YouTube and its watch history. A video gets into the history through the reports the app sends
 * while it plays. They are held here until Clef has decided, then sent as they are, or dropped.
 */
public final class HistoryFilter {
    static final String TAG = "HistoryFilter";
    private static final int MAX_HELD = 300;
    private static final int MAX_VIDEOS = 40;
    private static final long[] RETRY = {8_000, 45_000, 240_000};

    /** One video of this session. Guarded by itself. */
    private static final class Video {
        final String id;
        Boolean keep; // null: not decided yet
        boolean asking;
        int tries;
        final List<Runnable> held = new ArrayList<>();

        Video(String id) {
            this.id = id;
        }
    }

    private static final Map<String, Video> videos = Collections.synchronizedMap(new LinkedHashMap<String, Video>(16, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Video> e) {
            return size() > MAX_VIDEOS;
        }
    });
    private static final ThreadLocal<String> current = new ThreadLocal<>();
    private static final ExecutorService work = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "history-filter");
        t.setDaemon(true);
        return t;
    });
    static final Handler main = new Handler(Looper.getMainLooper());
    private static volatile String lastVideo;
    private static volatile String lastProblem;
    static volatile Runnable onChange;

    private HistoryFilter() {
    }

    // ---- called by YouTube ----

    /** MainActivity.onCreate */
    public static void onMain(Activity activity) {
        try {
            Store.init(activity);
            Intent open = new Intent(Intent.ACTION_VIEW).setClass(activity, FilterActivity.class);
            ShortcutManager shortcuts = activity.getSystemService(ShortcutManager.class);
            if (shortcuts != null) {
                shortcuts.addDynamicShortcuts(Collections.singletonList(new ShortcutInfo.Builder(activity, "relevance-history-filter")
                        .setShortLabel("History filter")
                        .setLongLabel("History filter")
                        .setIcon(Icon.createWithBitmap(Art.icon(activity)))
                        .setIntent(open)
                        .build()));
            }
            if (!Store.seen()) main.postDelayed(() -> introduce(activity), 2000);
        } catch (Exception e) {
            problem("The history filter could not start: " + e);
        }
    }

    /** Opens the setup screen once, as soon as no other dialog is in front. */
    private static void introduce(Activity activity) {
        if (Store.seen() || activity.isFinishing() || activity.isDestroyed()) return;
        if (activity.hasWindowFocus()) activity.startActivity(new Intent(activity, FilterActivity.class));
        else main.postDelayed(() -> introduce(activity), 1000);
    }

    /** Start of a report: which video it is about. */
    public static void about(String videoId) {
        current.set(videoId);
    }

    /** Takes the place of executor.execute(report). */
    public static void send(Executor executor, Runnable report) {
        String id = current.get();
        if (!Store.on()) {
            executor.execute(report);
            return;
        }
        if (id == null || id.isEmpty()) {
            problem("YouTube reported a video without saying which one. It was left out of your history.");
            return;
        }
        Runnable go = () -> {
            try {
                executor.execute(report);
            } catch (RejectedExecutionException e) {
                Log.w(TAG, "report came too late " + id);
            }
        };
        Video v = video(id);
        synchronized (v) {
            if (v.keep != null && v.keep) {
                go.run();
                return;
            }
            // also after "left out", so that the user can still put the video back
            if (v.held.size() < MAX_HELD) v.held.add(go);
            Log.d(TAG, "held " + v.held.size() + " " + id);
        }
        if (v.keep == null) decide(v, false);
    }

    /** The log event belongs to the report that was sent right before it. */
    public static boolean allowEvent() {
        return allow(current.get());
    }

    public static boolean allow(String videoId) {
        if (!Store.on()) return true;
        if (videoId == null || videoId.isEmpty()) return false;
        Video v = video(videoId);
        if (v.keep == null) decide(v, false);
        return v.keep != null && v.keep;
    }

    public static boolean allowTracking(Uri uri) {
        if (!Store.on()) return true;
        String id = null;
        if (uri != null && uri.isHierarchical()) for (String name : new String[]{"docid", "video_id", "v"}) if (id == null) id = uri.getQueryParameter(name);
        return allow(id != null ? id : lastVideo);
    }

    // ---- decisions ----

    private static Video video(String id) {
        lastVideo = id;
        synchronized (videos) {
            Video v = videos.get(id);
            if (v == null) {
                videos.put(id, v = new Video(id));
                v.keep = Store.known(id);
            }
            return v;
        }
    }

    private static void decide(Video v, boolean again) {
        synchronized (v) {
            if (v.keep != null || v.asking || (v.tries > 0 && !again)) return;
            v.asking = true;
            v.tries++;
        }
        work.execute(() -> {
            Entry e = new Entry(v.id);
            String rule = Store.rule();
            boolean retry = false;
            try {
                Clef.describe(e);
                e.score = Clef.ask(e.title, e.channel, rule, Store.account(), Store.token());
                e.verdict = e.score >= .5 ? Entry.KEPT : Entry.OUT;
            } catch (Clef.Problem p) {
                e.problem = p.getMessage();
                retry = p.retry;
            } catch (Exception p) {
                e.problem = "Something went wrong: " + p;
            }
            // the description was changed while Clef was thinking: ask again with the new one
            boolean stale = !rule.equals(Store.rule());
            synchronized (v) {
                v.asking = false;
                if (v.keep != null) return; // the user was faster
                if (!stale && e.problem == null) settle(v, e.verdict == Entry.KEPT);
            }
            if (stale) {
                decide(v, true);
                return;
            }
            Store.record(e, rule);
            changed();
            if (e.problem != null) {
                problem(e.problem);
                if (retry && v.tries <= RETRY.length) main.postDelayed(() -> decide(v, true), RETRY[v.tries - 1]);
            } else {
                lastProblem = null;
                if (e.verdict == Entry.OUT && Store.notes()) toast("Not added to your history: " + e.title);
            }
        });
    }

    /** Call with v locked. */
    private static void settle(Video v, boolean keep) {
        v.keep = keep;
        Log.d(TAG, (keep ? "kept, sending " : "left out, holding back ") + v.held.size() + " " + v.id);
        if (!keep) return;
        for (Runnable r : v.held) r.run();
        v.held.clear();
    }

    /** The user wants this video in the history. True if it could still be sent now. */
    static boolean putBack(String id) {
        Store.override(id);
        Video v = videos.get(id);
        boolean sent = false;
        if (v != null) synchronized (v) {
            sent = !v.held.isEmpty();
            settle(v, true);
        }
        changed();
        return sent;
    }

    /** The key or the description changed: what is still open can be asked again. */
    static void settingsChanged() {
        lastProblem = null;
        List<Video> open;
        synchronized (videos) {
            open = new ArrayList<>(videos.values());
        }
        for (Video v : open) {
            boolean ask;
            synchronized (v) {
                if (v.keep != null && !v.keep) v.keep = Store.known(v.id);
                ask = v.keep == null && !v.held.isEmpty();
                v.tries = 0;
            }
            if (ask && Store.on()) decide(v, true);
        }
    }

    private static void changed() {
        Runnable r = onChange;
        if (r != null) main.post(r);
    }

    private static void problem(String text) {
        Log.w(TAG, text);
        // once per problem, not for every video
        if (text.equals(lastProblem)) return;
        lastProblem = text;
        toast("History filter: " + text);
    }

    private static void toast(String text) {
        Context c = Store.context;
        if (c != null) main.post(() -> Toast.makeText(c, text, Toast.LENGTH_LONG).show());
    }
}
