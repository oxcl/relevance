package relevance.feed;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Stands between X and the home feed. A page of posts is judged while X is still loading it, before X stores it.
 * What doesn't fit is left out each time the feed is put together, so it stays in X's database and can come back.
 */
public final class FeedFilter {
    static final String TAG = "FeedFilter";
    /** The feeds that are filtered. Profiles, replies, searches, lists and bookmarks stay complete. */
    private static final Set<String> HOME = new HashSet<>(Arrays.asList("FOR_YOU", "FOLLOWING", "RANKED_FOLLOWING", "HOME_SUBSCRIBED"));
    /** How long the feed waits for decisions. What isn't decided by then is shown. */
    static long patience = 8_000;

    private static final ExecutorService work = Executors.newFixedThreadPool(12, r -> {
        Thread t = new Thread(r, "feed-filter");
        t.setDaemon(true);
        return t;
    });
    static final Handler main = new Handler(Looper.getMainLooper());
    private static final Map<String, CountDownLatch> asking = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Field> kinds = new ConcurrentHashMap<>();
    /** After an error that concerns every post: when to ask again. */
    private static volatile long pausedUntil;
    private static volatile String lastProblem;
    private static volatile boolean introducing;
    private static int emptyPages;
    private static WeakReference<Activity> front = new WeakReference<>(null);
    static volatile Runnable onChange;

    private FeedFilter() {
    }

    // ---- called by X ----

    /** MainActivity.onCreate */
    public static void onMain(Activity activity) {
        try {
            Store.init(activity);
            front = new WeakReference<>(activity);
            Intent open = new Intent(Intent.ACTION_VIEW).setClass(activity, FilterActivity.class);
            ShortcutManager shortcuts = activity.getSystemService(ShortcutManager.class);
            if (shortcuts != null) shortcuts.addDynamicShortcuts(Collections.singletonList(new ShortcutInfo.Builder(activity, "relevance-feed-filter")
                    .setShortLabel("Feed filter")
                    .setLongLabel("Feed filter")
                    .setIcon(Icon.createWithBitmap(Art.icon(activity)))
                    .setIntent(open)
                    .setRank(0)
                    .build()));
        } catch (Exception e) {
            problem("It could not start: " + e);
        }
    }

    /** A page has arrived and is about to be stored. Holds it until its posts are judged. */
    public static void loaded(Object timeline, List<?> items) {
        if (items == null) return;
        try {
            if (!home(timeline)) return;
            introduce();
            if (!Store.on()) return;
            String rules = Store.rules();
            List<Posts.Unit> units = units(items);
            judge(units, rules);
            slowDown(units, rules);
        } catch (Throwable e) {
            broken(e);
        }
    }

    /** The feed is about to be shown. Gives back the same items without the hidden ones. */
    public static List<?> visible(Object timeline, List<?> items) {
        if (items == null) return null;
        try {
            if (!home(timeline) || !Store.on()) return items;
            String rules = Store.rules();
            Posts.Unit[] of = new Posts.Unit[items.size()];
            List<Posts.Unit> units = new ArrayList<>();
            for (int i = 0; i < of.length; i++) if ((of[i] = read(items.get(i))) != null) units.add(of[i]);
            // posts that X had stored before the filter was switched on, or before a description was changed
            judge(units, rules);
            List<Object> left = new ArrayList<>(items.size());
            for (int i = 0; i < of.length; i++)
                if (of[i] == null || !Boolean.FALSE.equals(Store.known(of[i].id, rules))) left.add(items.get(i));
            return left;
        } catch (Throwable e) {
            broken(e);
            return items;
        }
    }

    // ---- reading ----

    private static boolean home(Object timeline) throws IllegalAccessException {
        Field f = kinds.get(timeline.getClass());
        if (f == null) {
            for (Field x : timeline.getClass().getDeclaredFields()) if (x.getType().isEnum())
                for (Object c : x.getType().getEnumConstants()) if (((Enum<?>) c).name().equals("FOR_YOU")) f = x;
            if (f == null) throw new IllegalStateException("The kind of timeline was not found");
            f.setAccessible(true);
            kinds.put(timeline.getClass(), f);
        }
        Enum<?> kind = (Enum<?>) f.get(timeline);
        return kind != null && HOME.contains(kind.name());
    }

    private static List<Posts.Unit> units(List<?> items) {
        List<Posts.Unit> all = new ArrayList<>();
        for (Object item : items) {
            Posts.Unit u = read(item);
            if (u != null) all.add(u);
        }
        return all;
    }

    private static Posts.Unit read(Object item) {
        try {
            return Posts.unit(item);
        } catch (Exception e) {
            broken(e);
            return null;
        }
    }

    // ---- deciding ----

    /** Asks about everything that isn't decided yet, all at once, and waits for the answers. */
    private static void judge(List<Posts.Unit> units, String rules) throws InterruptedException {
        if (SystemClock.elapsedRealtime() < pausedUntil) return;
        String show = Store.show(), hide = Store.hide(), key = Store.key();
        List<CountDownLatch> open = new ArrayList<>();
        for (Posts.Unit u : units) {
            if (Store.known(u.id, rules) != null) continue;
            String name = u.id + rules;
            CountDownLatch mine = new CountDownLatch(1), other = asking.putIfAbsent(name, mine);
            open.add(other != null ? other : mine);
            if (other == null) work.execute(() -> {
                try {
                    // it may have been decided between the look above and now
                    if (Store.known(u.id, rules) == null) decide(u, rules, show, hide, key);
                } finally {
                    asking.remove(name);
                    mine.countDown();
                }
            });
        }
        if (open.isEmpty()) return;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Log.w(TAG, "can't wait here");
            return;
        }
        long start = SystemClock.elapsedRealtime(), end = start + patience;
        for (CountDownLatch l : open) if (!l.await(Math.max(0, end - SystemClock.elapsedRealtime()), TimeUnit.MILLISECONDS)) break;
        Log.d(TAG, open.size() + " posts in " + (SystemClock.elapsedRealtime() - start) + " ms");
    }

    private static void decide(Posts.Unit u, String rules, String show, String hide, String key) {
        if (SystemClock.elapsedRealtime() < pausedUntil) return;
        Entry e = new Entry(u.id);
        e.author = u.author;
        e.handle = u.handle;
        e.text = excerpt(u.text);
        e.rules = rules;
        try {
            double[] fit = Jev.ask(u.state, show, hide, key);
            e.show = fit[0];
            e.hide = fit[1];
            e.decide();
            lastProblem = null;
        } catch (Jev.Problem p) {
            e.problem = p.getMessage();
            if (p.pause == 0) e.verdict = Entry.SHOWN; // asking again would give the same answer
            else if (rules.equals(Store.rules()) && key.equals(Store.key())) {
                pausedUntil = SystemClock.elapsedRealtime() + p.pause * 1000L;
                problem("Paused. " + p.getMessage());
            }
        } catch (RuntimeException p) {
            e.problem = "Something went wrong: " + p;
            e.verdict = Entry.SHOWN;
        }
        Store.record(e);
        changed();
    }

    /** If nothing on a page fits, X asks for the next one right away. That must not become a race through the whole feed. */
    private static void slowDown(List<Posts.Unit> units, String rules) throws InterruptedException {
        if (units.isEmpty()) return;
        boolean empty = true;
        for (Posts.Unit u : units) if (!Boolean.FALSE.equals(Store.known(u.id, rules))) empty = false;
        int n;
        synchronized (FeedFilter.class) {
            n = emptyPages = empty ? emptyPages + 1 : 0;
        }
        if (n > 2 && Looper.myLooper() != Looper.getMainLooper()) Thread.sleep(Math.min(20, 2 * (n - 2)) * 1000L);
    }

    private static String excerpt(String s) {
        s = s.replaceAll("\\s+", " ").trim();
        if (s.length() <= 240) return s;
        return s.substring(0, Character.isHighSurrogate(s.charAt(239)) ? 239 : 240) + "…";
    }

    // ---- the setup screen ----

    /** Opens the setup screen once, when the user has signed in and the feed loads for the first time. */
    private static void introduce() {
        if (introducing || !Store.ready() || Store.seen()) return;
        introducing = true;
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                Activity a = front.get();
                if (Store.seen() || a == null || a.isFinishing() || a.isDestroyed()) {
                    introducing = false;
                    return;
                }
                if (a.hasWindowFocus()) a.startActivity(new Intent(a, FilterActivity.class));
                else main.postDelayed(this, 1500);
            }
        }, 2500);
    }

    /** The key or a description changed, or the filter was switched on: ask again at once. */
    static void settingsChanged() {
        lastProblem = null;
        pausedUntil = 0;
        synchronized (FeedFilter.class) {
            emptyPages = 0;
        }
    }

    private static void changed() {
        Runnable r = onChange;
        if (r != null) {
            main.removeCallbacks(r);
            main.postDelayed(r, 120);
        }
    }

    private static void broken(Throwable e) {
        Log.w(TAG, e);
        problem("Paused. It doesn't fit this version of X. (" + e + ")");
    }

    private static synchronized void problem(String text) {
        // once per problem, not for every post
        if (text.equals(lastProblem)) return;
        lastProblem = text;
        Log.w(TAG, text);
        Context c = Store.context;
        if (c != null) main.post(() -> Toast.makeText(c, "Feed filter: " + text, Toast.LENGTH_LONG).show());
    }
}
