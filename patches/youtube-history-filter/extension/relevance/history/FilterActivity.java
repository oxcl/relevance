package relevance.history;

import android.animation.LayoutTransition;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Where the filter is set up, and where every decision can be seen. */
public final class FilterActivity extends Activity {
    private static final String KEYS_PAGE = "https://openrouter.ai/settings/keys";
    private static final Pattern VIDEO = Pattern.compile("(?:v=|youtu\\.be/|shorts/|live/|embed/)([\\w-]{11})");

    private Art art;
    private Art.Gate gate;
    private Art.Toggle toggle;
    private TextView status, saved, connection, tryResult, connect, change, check;
    private EditText rule, key, link;
    private LinearLayout page, list, keys, ruleCard, keyCard;
    private Art.Meter tryMeter;
    private final Set<String> seen = new HashSet<>();
    private final Runnable saveRule = this::saveRule;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Store.init(this);
        Store.set("seen", true);
        art = new Art(this);
        getWindow().setStatusBarColor(art.bg);
        getWindow().setNavigationBarColor(art.bg);
        if (!art.dark) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(art.bg);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOnApplyWindowInsetsListener((v, i) -> {
            v.setPadding(0, i.getSystemWindowInsetTop(), 0, i.getSystemWindowInsetBottom());
            return i;
        });
        page = column();
        page.setPadding(art.px(20), art.px(20), art.px(20), art.px(40));
        page.setFocusableInTouchMode(true); // so that the keyboard doesn't open by itself
        scroll.addView(page);
        setContentView(scroll);

        header();
        ruleCard();
        keyCard();
        tryCard();
        decisions();
        page.setLayoutTransition(new LayoutTransition());
        page.getLayoutTransition().enableTransitionType(LayoutTransition.CHANGING);
        refresh(false);

        if (ValueAnimator.areAnimatorsEnabled()) for (int i = 0; i < page.getChildCount(); i++) {
            View v = page.getChildAt(i);
            v.setAlpha(0);
            v.setTranslationY(art.px(28));
            v.animate().alpha(1).translationY(0).setStartDelay(60L * i).setDuration(520).setInterpolator(new DecelerateInterpolator(2.2f));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        HistoryFilter.onChange = () -> refresh(true);
        refresh(true);
    }

    @Override
    protected void onPause() {
        super.onPause();
        HistoryFilter.onChange = null;
        saveRule();
    }

    // ---- the parts of the page ----

    private void header() {
        LinearLayout row = row();
        LinearLayout words = column();
        words.addView(text("History filter", 30, art.ink, true));
        status = text("", 15, art.soft, false);
        status.setPadding(0, art.px(4), art.px(12), 0);
        words.addView(status);
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        toggle = new Art.Toggle(this, art);
        toggle.setContentDescription("History filter");
        toggle.setOnClickListener(v -> flip());
        row.addView(toggle);
        page.addView(row);
        gate = new Art.Gate(this, art);
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(-1, art.px(150));
        wide.leftMargin = wide.rightMargin = -art.px(20);
        page.setClipToPadding(false);
        page.addView(gate, wide);
        gate.setOn(Store.on(), false);
        toggle.set(Store.on(), false);
    }

    private void ruleCard() {
        ruleCard = card();
        LinearLayout top = row();
        top.addView(text("What belongs in your history", 17, art.ink, true), new LinearLayout.LayoutParams(0, -2, 1));
        saved = text("Saved", 13, art.kept, false);
        saved.setAlpha(0);
        top.addView(saved);
        ruleCard.addView(top);
        rule = field("Videos in German, videos about programming, anything related to gaming", false);
        rule.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        rule.setMinLines(3);
        rule.setGravity(Gravity.TOP);
        rule.setText(Store.rule());
        rule.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void afterTextChanged(Editable e) {
                rule.removeCallbacks(saveRule);
                rule.postDelayed(saveRule, 900);
            }
        });
        ruleCard.addView(rule, below(12));
        ruleCard.addView(text("Clef compares this with the title and channel of each video you play. You can also say what to leave out: “Everything except celebrity gossip”.", 13, art.soft, false), below(10));
        page.addView(ruleCard, below(4));
    }

    private void keyCard() {
        keyCard = card();
        LinearLayout top = row();
        LinearLayout words = column();
        words.addView(text("OpenRouter", 17, art.ink, true));
        connection = text("", 13, art.soft, false);
        words.addView(connection);
        top.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        change = button("Change", false);
        change.setOnClickListener(v -> openKeys(keys.getVisibility() != View.VISIBLE));
        top.addView(change);
        keyCard.addView(top);

        keys = column();
        keys.addView(text("Clef runs at OpenRouter. Create a key there and paste it here. It needs a little credit: one dollar is enough for thousands of videos.", 14, art.soft, false), below(8));
        TextView get = button("Open OpenRouter", false);
        get.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(KEYS_PAGE))));
        LinearLayout.LayoutParams wrap = below(10);
        wrap.width = -2;
        keys.addView(get, wrap);
        key = field("API key, starts with sk-or-", true);
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setTypeface(Typeface.DEFAULT); // password fields are monospaced otherwise
        key.setText(Store.key());
        key.setImeOptions(EditorInfo.IME_ACTION_GO); // the keyboard covers the button
        key.setOnEditorActionListener((v, action, event) -> {
            if (event != null && event.getAction() != KeyEvent.ACTION_DOWN) return true;
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(), 0);
            if (connect.isEnabled()) connect();
            return true;
        });
        keys.addView(key, below(12));
        connect = button("Connect", true);
        connect.setOnClickListener(v -> connect());
        keys.addView(connect, below(12));
        keyCard.addView(keys);
        page.addView(keyCard, below(12));
        openKeys(!Store.connected());
    }

    private void tryCard() {
        LinearLayout c = card();
        c.addView(text("Try it on a video", 17, art.ink, true));
        LinearLayout row = row();
        link = field("Paste a YouTube link", true);
        row.addView(link, new LinearLayout.LayoutParams(0, -2, 1));
        check = button("Check", false);
        check.setOnClickListener(v -> check());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.leftMargin = art.px(8);
        row.addView(check, p);
        c.addView(row, below(12));
        tryResult = text("", 14, art.ink, false);
        tryResult.setVisibility(View.GONE);
        c.addView(tryResult, below(12));
        tryMeter = new Art.Meter(this, art);
        tryMeter.setVisibility(View.GONE);
        LinearLayout.LayoutParams m = below(8);
        m.height = art.px(10);
        c.addView(tryMeter, m);
        page.addView(c, below(12));
    }

    private void decisions() {
        LinearLayout top = row();
        top.setPadding(art.px(4), art.px(20), 0, 0);
        top.addView(text("Decisions", 20, art.ink, true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView notes = button(notesText(), false, art.card);
        notes.setOnClickListener(v -> {
            Store.set("notes", !Store.notes());
            notes.setText(notesText());
        });
        top.addView(notes);
        TextView clear = button("Clear", false, art.card);
        clear.setOnClickListener(v -> new AlertDialog.Builder(this, art.dark ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setMessage("Clear this list? Your YouTube history stays as it is. Videos you put back by hand are decided anew.")
                .setPositiveButton("Clear", (d, w) -> {
                    Store.clear();
                    refresh(true);
                })
                .setNegativeButton("Cancel", null).show());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.leftMargin = art.px(8);
        top.addView(clear, p);
        page.addView(top);
        list = column();
        page.addView(list, below(8));
    }

    private static String notesText() {
        return Store.notes() ? "Notes on" : "Notes off";
    }

    // ---- what the buttons do ----

    private void flip() {
        saveRule();
        if (Store.on()) Store.set("enabled", false);
        else if (Store.rule().isEmpty()) {
            missing(ruleCard, rule);
            return;
        } else if (!Store.connected()) {
            openKeys(true);
            missing(keyCard, key);
            return;
        } else Store.set("enabled", true);
        toggle.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
        HistoryFilter.settingsChanged();
        refresh(true);
    }

    /** Points at the card that still needs something. */
    private void missing(View card, EditText field) {
        field.requestFocus();
        ObjectAnimator a = ObjectAnimator.ofFloat(card, View.TRANSLATION_X, 0, art.px(10), -art.px(8), art.px(5), -art.px(2), 0);
        a.setDuration(420);
        a.start();
    }

    private void saveRule() {
        rule.removeCallbacks(saveRule);
        String now = rule.getText().toString().trim();
        if (now.equals(Store.rule())) return;
        Store.set("rule", now);
        HistoryFilter.settingsChanged();
        saved.animate().cancel();
        saved.setAlpha(1);
        saved.animate().alpha(0).setStartDelay(1400).setDuration(500);
        refresh(true);
    }

    private void openKeys(boolean open) {
        keys.setVisibility(open ? View.VISIBLE : View.GONE);
        change.setText(open ? "Close" : "Change");
        change.setVisibility(Store.connected() ? View.VISIBLE : View.GONE);
        if (Store.connected()) connection(art.kept, "Connected");
        else connection(art.soft, "Not connected yet");
    }

    private void connection(int color, String text) {
        connection.setText(text);
        connection.setTextColor(color);
    }

    private void connect() {
        String k = key.getText().toString().trim();
        // other keys, such as one from Cloudflare, are not sent to OpenRouter
        if (!k.startsWith("sk-or-")) {
            connection(art.out, k.isEmpty() ? "The key is missing" : "A key from OpenRouter starts with sk-or-");
            missing(keyCard, key);
            return;
        }
        saveRule();
        busy(connect, true, "Asking Clef…");
        background(() -> {
            String problem = null;
            try {
                Clef.ask("Learn Python - Full Course for Beginners", "freeCodeCamp.org", "Videos about programming", k);
            } catch (Clef.Problem p) {
                problem = p.getMessage();
            }
            String why = problem;
            show(() -> {
                busy(connect, false, "Connect");
                if (why != null) {
                    connection(art.out, why);
                    return;
                }
                Store.connect(k);
                // it was set up to be used
                Store.set("enabled", true);
                openKeys(false);
                HistoryFilter.settingsChanged();
                refresh(true);
            });
        });
    }

    private void check() {
        saveRule();
        String s = link.getText().toString().trim();
        Matcher m = VIDEO.matcher(s);
        String id = m.find() ? m.group(1) : s.matches("[\\w-]{11}") ? s : null;
        String wrong = id == null ? "This isn't a link to a YouTube video." : Store.rule().isEmpty() ? "Write down first what belongs in your history." : !Store.connected() ? "Connect OpenRouter first." : null;
        if (wrong != null) {
            result(wrong, art.out, -1);
            return;
        }
        busy(check, true, "…");
        background(() -> {
            Entry e = new Entry(id);
            try {
                Clef.describe(e);
                e.score = Clef.ask(e.title, e.channel, Store.rule(), Store.key());
            } catch (Clef.Problem p) {
                e.problem = p.getMessage();
            }
            show(() -> {
                busy(check, false, "Check");
                if (e.problem != null) result(e.problem, art.out, -1);
                else result((e.score >= .5 ? "Would be kept: " : "Would be left out: ") + e.title, e.score >= .5 ? art.kept : art.out, e.score);
            });
        });
    }

    private void result(String text, int color, double score) {
        tryResult.setText(text);
        tryResult.setTextColor(color);
        tryResult.setVisibility(View.VISIBLE);
        tryMeter.setVisibility(score < 0 ? View.GONE : View.VISIBLE);
        if (score >= 0) tryMeter.set(score, true);
    }

    // ---- the list ----

    private void refresh(boolean animate) {
        boolean on = Store.on();
        List<Entry> all = Store.entries();
        int kept = 0, out = 0;
        for (Entry e : all) {
            if (e.verdict == Entry.KEPT) kept++;
            else out++;
        }
        status.setText(on ? (all.isEmpty() ? "On. The next video you play is the first to be checked." : kept + " kept, " + out + " left out")
                : Store.rule().isEmpty() ? "Off. Start by writing down what you want to see."
                : !Store.connected() ? "Off. Connect OpenRouter to switch it on."
                : "Off. Everything you play goes into your history.");
        if (toggle.isSelected() != on) {
            toggle.set(on, animate);
            gate.setOn(on, animate);
        }
        list.removeAllViews();
        if (all.isEmpty()) {
            TextView none = text("Videos appear here as you play them, with what was decided and how sure Clef was.", 14, art.soft, false);
            none.setPadding(art.px(4), art.px(4), art.px(4), 0);
            list.addView(none);
        }
        for (int i = 0; i < Math.min(all.size(), 60); i++) {
            Entry e = all.get(i);
            boolean fresh = seen.add(e.id + e.at + e.verdict) && animate;
            View v = entry(e, fresh);
            list.addView(v, below(i == 0 ? 0 : 8));
            if (fresh) {
                v.setAlpha(0);
                v.setScaleX(.94f);
                v.setScaleY(.94f);
                v.animate().alpha(1).scaleX(1).scaleY(1).setDuration(420).setInterpolator(new OvershootInterpolator(1.4f));
            }
        }
    }

    private View entry(Entry e, boolean fresh) {
        LinearLayout c = card();
        c.setPadding(art.px(12), art.px(12), art.px(12), art.px(12));
        LinearLayout row = row();
        row.setGravity(Gravity.TOP);
        ImageView picture = new ImageView(this);
        picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
        picture.setBackgroundColor(art.field);
        round(picture, 10);
        ColorMatrix gray = new ColorMatrix();
        gray.setSaturation(e.verdict == Entry.KEPT ? 1 : 0);
        picture.setColorFilter(new ColorMatrixColorFilter(gray));
        picture.setAlpha(e.verdict == Entry.KEPT ? 1 : .6f);
        thumbnail(e.id, picture);
        row.addView(picture, new LinearLayout.LayoutParams(art.px(104), art.px(58)));

        LinearLayout words = column();
        TextView title = text(e.title.isEmpty() ? "Video " + e.id : e.title, 14, art.ink, true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(title);
        TextView by = text((e.channel.isEmpty() ? "" : e.channel + ", ") + (System.currentTimeMillis() - e.at < DateUtils.MINUTE_IN_MILLIS ? "just now" : DateUtils.getRelativeTimeSpanString(e.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)), 12, art.soft, false);
        by.setPadding(0, art.px(3), 0, 0);
        words.addView(by);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(0, -2, 1);
        wp.leftMargin = art.px(12);
        row.addView(words, wp);
        c.addView(row);

        LinearLayout foot = row();
        String label = e.byUser ? "Kept by you" : e.verdict == Entry.KEPT ? "Kept" : e.verdict == Entry.OUT ? "Left out" : "Not decided, left out";
        foot.addView(text(label, 13, e.verdict == Entry.KEPT ? art.kept : art.out, true));
        if (e.score >= 0 && !e.byUser) {
            Art.Meter meter = new Art.Meter(this, art);
            meter.set(e.score, fresh);
            meter.setContentDescription("Fits to " + Math.round(e.score * 100) + " percent");
            LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(0, art.px(10), 1);
            mp.leftMargin = art.px(12);
            mp.rightMargin = art.px(10);
            foot.addView(meter, mp);
            foot.addView(text(Math.round(e.score * 100) + "%", 12, art.soft, false));
        } else foot.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        if (e.verdict != Entry.KEPT) {
            TextView keep = button("Keep it", false);
            keep.setOnClickListener(v -> {
                if (!HistoryFilter.putBack(e.id)) Toast.makeText(this, "This playback is over. It will be added when you play the video again.", Toast.LENGTH_LONG).show();
            });
            LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(-2, -2);
            kp.leftMargin = art.px(10);
            foot.addView(keep, kp);
        }
        c.addView(foot, below(8));
        if (e.problem != null) c.addView(text(e.problem, 13, art.soft, false), below(4));
        return c;
    }

    private static final android.util.LruCache<String, Bitmap> pictures = new android.util.LruCache<>(80);

    private void thumbnail(String id, ImageView into) {
        Bitmap b = pictures.get(id);
        if (b != null) {
            into.setImageBitmap(b);
            return;
        }
        background(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL("https://i.ytimg.com/vi/" + id + "/mqdefault.jpg").openConnection();
                c.setConnectTimeout(10_000);
                c.setReadTimeout(10_000);
                try (InputStream in = c.getInputStream()) {
                    Bitmap got = BitmapFactory.decodeStream(in);
                    if (got == null) return;
                    pictures.put(id, got);
                    show(() -> into.setImageBitmap(got));
                } finally {
                    c.disconnect();
                }
            } catch (java.io.IOException e) {
                // the title is enough
            }
        });
    }

    // ---- building blocks ----

    private static final java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);

    private void background(Runnable r) {
        pool.execute(r);
    }

    private void show(Runnable r) {
        runOnUiThread(() -> {
            if (!isDestroyed()) r.run();
        });
    }

    private void busy(TextView b, boolean busy, String text) {
        b.setEnabled(!busy);
        b.setText(text);
        b.animate().alpha(busy ? .6f : 1).setDuration(180);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout card() {
        LinearLayout l = column();
        l.setPadding(art.px(18), art.px(16), art.px(18), art.px(18));
        l.setBackground(shape(art.card, 22));
        return l;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(art.px(radius));
        return d;
    }

    private LinearLayout.LayoutParams below(int gap) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = art.px(gap);
        return p;
    }

    private TextView text(String s, int size, int color, boolean strong) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.12f);
        if (strong) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        if (size >= 28) t.setLetterSpacing(-.02f);
        return t;
    }

    private EditText field(String hint, boolean single) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(Art.alpha(art.soft, .75f));
        e.setTextColor(art.ink);
        e.setTextSize(16);
        if (single) {
            e.setSingleLine();
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setMinHeight(art.px(48));
        }
        GradientDrawable d = shape(art.field, 14);
        e.setBackground(d);
        e.setPadding(art.px(14), art.px(12), art.px(14), art.px(12));
        e.setOnFocusChangeListener((v, has) -> {
            ValueAnimator a = ValueAnimator.ofFloat(has ? 0 : 1, has ? 1 : 0);
            a.setDuration(200);
            a.addUpdateListener(x -> d.setStroke(art.px(2), Art.alpha(art.kept, (float) x.getAnimatedValue())));
            a.start();
        });
        return e;
    }

    private TextView button(String s, boolean main) {
        return button(s, main, main ? art.kept : art.field);
    }

    private TextView button(String s, boolean main, int fill) {
        TextView b = text(s, main ? 16 : 14, main ? art.onKept : art.ink, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(art.px(main ? 50 : 40));
        b.setPadding(art.px(16), 0, art.px(16), 0);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(Art.alpha(main ? art.onKept : art.ink, .14f)), shape(fill, main ? 16 : 20), null));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnTouchListener((v, m) -> {
            int a = m.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) v.animate().scaleX(.95f).scaleY(.95f).setDuration(90);
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL)
                v.animate().scaleX(1).scaleY(1).setDuration(320).setInterpolator(new OvershootInterpolator(2.6f));
            return false;
        });
        return b;
    }

    private void round(View v, int radius) {
        v.setClipToOutline(true);
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View x, Outline o) {
                o.setRoundRect(0, 0, x.getWidth(), x.getHeight(), art.px(radius));
            }
        });
    }
}
