package relevance.feed;

import android.animation.LayoutTransition;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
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
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Where the filter is set up, and where every decision can be seen. */
public final class FilterActivity extends Activity {
    private static final String KEYS_PAGE = "https://openrouter.ai/settings/keys";

    private Art art;
    private Art.Feed feed;
    private Art.Toggle toggle;
    private TextView status, saved, connection, tryResult, connect, change, check, hiddenTab, shownTab;
    private EditText show, hide, key, sample;
    private LinearLayout page, list, keys, ruleCard, keyCard, tryMeters;
    private boolean showHidden = true;
    private final Set<String> seen = new HashSet<>();
    private final Runnable saveRules = this::saveRules;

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
        page.setClipToPadding(false);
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
        FeedFilter.onChange = () -> refresh(true);
        refresh(true);
    }

    @Override
    protected void onPause() {
        super.onPause();
        FeedFilter.onChange = null;
        saveRules();
    }

    // ---- the parts of the page ----

    private void header() {
        LinearLayout row = row();
        LinearLayout words = column();
        words.addView(text("Feed filter", 30, art.ink, true));
        status = text("", 15, art.soft, false);
        status.setPadding(0, art.px(4), art.px(12), 0);
        words.addView(status);
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        toggle = new Art.Toggle(this, art);
        toggle.setContentDescription("Feed filter");
        toggle.setOnClickListener(v -> flip());
        row.addView(toggle);
        page.addView(row);
        feed = new Art.Feed(this, art);
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(-1, art.px(150));
        wide.leftMargin = wide.rightMargin = -art.px(20);
        page.addView(feed, wide);
        feed.setOn(Store.on(), false);
        toggle.set(Store.on(), false);
    }

    private void ruleCard() {
        ruleCard = card();
        LinearLayout top = row();
        top.addView(text("Show me", 17, art.kept, true), new LinearLayout.LayoutParams(0, -2, 1));
        saved = text("Saved", 13, art.kept, false);
        saved.setAlpha(0);
        top.addView(saved);
        ruleCard.addView(top);
        show = rule("Programming, Android, science, and everything from @NASA", Store.show(), art.kept);
        ruleCard.addView(show, below(10));
        ruleCard.addView(text("Hide from me", 17, art.out, true), below(20));
        hide = rule("Politics, crypto, posts made only to upset people", Store.hide(), art.out);
        ruleCard.addView(hide, below(10));
        ruleCard.addView(text("Write it the way you would tell a person. One of the two is enough. If you fill in the first, everything that doesn’t fit it is hidden. If a post fits both, it is hidden.", 13, art.soft, false), below(12));
        page.addView(ruleCard, below(4));
    }

    private EditText rule(String hint, String value, int accent) {
        EditText e = field(hint, false, accent);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setMinLines(2);
        e.setGravity(Gravity.TOP);
        e.setText(value);
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void afterTextChanged(Editable x) {
                page.removeCallbacks(saveRules);
                page.postDelayed(saveRules, 1500);
            }
        });
        return e;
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
        keys.addView(text("The decisions are made by Jev, which runs at OpenRouter. Create a key there and paste it here. The key you use in YouTube’s history filter works too. It needs a little credit: a dollar lasts for tens of thousands of posts.", 14, art.soft, false), below(8));
        TextView get = button("Open OpenRouter", false);
        get.setOnClickListener(v -> open(Uri.parse(KEYS_PAGE), false));
        LinearLayout.LayoutParams wrap = below(10);
        wrap.width = -2;
        keys.addView(get, wrap);
        key = field("API key, starts with sk-or-", true, art.kept);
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
        c.addView(text("Try it", 17, art.ink, true));
        sample = field("Write or paste a post", false, art.kept);
        sample.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        sample.setMinLines(2);
        sample.setGravity(Gravity.TOP);
        c.addView(sample, below(12));
        check = button("Check", false);
        check.setOnClickListener(v -> check());
        c.addView(check, below(10));
        tryResult = text("", 15, art.ink, true);
        tryResult.setVisibility(View.GONE);
        c.addView(tryResult, below(14));
        tryMeters = column();
        c.addView(tryMeters, below(4));
        page.addView(c, below(12));
    }

    private void decisions() {
        LinearLayout top = row();
        top.setPadding(art.px(4), art.px(20), 0, 0);
        top.addView(text("Decisions", 20, art.ink, true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView clear = button("Clear", false, art.card);
        clear.setOnClickListener(v -> new AlertDialog.Builder(this, art.dark ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setMessage("Clear this list? Posts that are still in your feed are decided anew, also those you decided by hand.")
                .setPositiveButton("Clear", (d, w) -> {
                    Store.clear();
                    refresh(true);
                })
                .setNegativeButton("Cancel", null).show());
        top.addView(clear);
        page.addView(top);
        LinearLayout tabs = row();
        hiddenTab = tab(true);
        shownTab = tab(false);
        tabs.addView(hiddenTab);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.leftMargin = art.px(8);
        tabs.addView(shownTab, p);
        page.addView(tabs, below(8));
        list = column();
        page.addView(list, below(12));
    }

    private TextView tab(boolean hidden) {
        TextView t = button("", false, art.card);
        t.setOnClickListener(v -> {
            if (showHidden == hidden) return;
            showHidden = hidden;
            seen.clear(); // the other list comes in anew
            refresh(true);
        });
        return t;
    }

    // ---- what the buttons do ----

    private void flip() {
        saveRules();
        if (Store.on()) Store.set("enabled", false);
        else if (!Store.described()) {
            missing(ruleCard, show);
            return;
        } else if (!Store.connected()) {
            openKeys(true);
            missing(keyCard, key);
            return;
        } else Store.set("enabled", true);
        toggle.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
        FeedFilter.settingsChanged();
        refresh(true);
    }

    /** Points at the card that still needs something. */
    private void missing(View card, EditText field) {
        field.requestFocus();
        ObjectAnimator a = ObjectAnimator.ofFloat(card, View.TRANSLATION_X, 0, art.px(10), -art.px(8), art.px(5), -art.px(2), 0);
        a.setDuration(420);
        a.start();
    }

    private void saveRules() {
        page.removeCallbacks(saveRules);
        String a = show.getText().toString().trim(), b = hide.getText().toString().trim();
        if (a.equals(Store.show()) && b.equals(Store.hide())) return;
        Store.set("show", a);
        Store.set("hide", b);
        FeedFilter.settingsChanged();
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

    private static JSONObject post(String author, String text) {
        try {
            return new JSONObject().put("author", author).put("text", text);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private void connect() {
        String k = key.getText().toString().trim();
        // other keys are not sent to OpenRouter
        if (!k.startsWith("sk-or-")) {
            connection(art.out, k.isEmpty() ? "The key is missing" : "A key from OpenRouter starts with sk-or-");
            missing(keyCard, key);
            return;
        }
        saveRules();
        busy(connect, true, "Asking Jev…");
        background(() -> {
            String problem = null;
            try {
                Jev.ask(post("NASA @NASA", "The Moon will pass in front of the Sun on Monday."), "Space and science", "", k);
            } catch (Jev.Problem p) {
                problem = p.getMessage();
            }
            String why = problem;
            show(() -> {
                busy(connect, false, "Connect");
                if (why != null) {
                    connection(art.out, why);
                    return;
                }
                Store.set("openrouter", k);
                // it was set up to be used
                Store.set("enabled", true);
                openKeys(false);
                FeedFilter.settingsChanged();
                refresh(true);
            });
        });
    }

    private void check() {
        saveRules();
        String s = sample.getText().toString().trim();
        String wrong = s.isEmpty() ? "Write a post first." : !Store.described() ? "Describe first what to show or what to hide." : !Store.connected() ? "Connect OpenRouter first." : null;
        if (wrong != null) {
            result(wrong, null);
            return;
        }
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(sample.getWindowToken(), 0);
        busy(check, true, "Asking Jev…");
        background(() -> {
            Entry e = new Entry("");
            try {
                double[] fit = Jev.ask(post("Somebody @somebody", s), Store.show(), Store.hide(), Store.key());
                e.show = fit[0];
                e.hide = fit[1];
                e.decide();
            } catch (Jev.Problem p) {
                e.problem = p.getMessage();
            }
            show(() -> {
                busy(check, false, "Check");
                if (e.problem != null) result(e.problem, null);
                else result(e.verdict == Entry.SHOWN ? "You would see it" : "It would be hidden", e);
            });
        });
    }

    private void result(String text, Entry e) {
        tryResult.setText(text);
        tryResult.setTextColor(e != null && e.verdict == Entry.SHOWN ? art.kept : art.out);
        tryResult.setVisibility(View.VISIBLE);
        tryMeters.removeAllViews();
        if (e != null) meters(tryMeters, e, true);
    }

    /** One line for each description that is in use. */
    private void meters(LinearLayout into, Entry e, boolean animate) {
        if (e.show >= 0) into.addView(meter("Show me", e.show, e.show >= .5 ? art.kept : art.soft, animate), below(6));
        if (e.hide >= 0) into.addView(meter("Hide from me", e.hide, e.hide >= .5 ? art.out : art.soft, animate), below(6));
    }

    private View meter(String label, double fit, int color, boolean animate) {
        LinearLayout r = row();
        int percent = (int) Math.round(fit * 100);
        TextView name = text(label, 12, art.soft, false);
        r.addView(name, new LinearLayout.LayoutParams(art.px(92), -2));
        Art.Meter m = new Art.Meter(this, art);
        m.set(fit, color, animate);
        r.addView(m, new LinearLayout.LayoutParams(0, art.px(10), 1));
        TextView n = text(percent + "%", 12, color, true);
        n.setGravity(Gravity.END);
        r.addView(n, new LinearLayout.LayoutParams(art.px(44), -2));
        r.setContentDescription(label + ": fits to " + percent + " percent");
        return r;
    }

    // ---- the list ----

    private void refresh(boolean animate) {
        boolean on = Store.on();
        List<Entry> all = Store.entries(), chosen = new ArrayList<>();
        int hidden = 0, shown = 0;
        for (Entry e : all) {
            boolean h = e.verdict == Entry.HIDDEN;
            if (h) hidden++;
            else shown++;
            if (h == showHidden) chosen.add(e);
        }
        status.setText(on ? (all.isEmpty() ? "On. Pull down in your feed to try it." : "On. Changes count from the next time your feed loads.")
                : !Store.described() ? "Off. Start by describing what you want to see, or what not."
                : !Store.connected() ? "Off. Connect OpenRouter to switch it on."
                : "Off. You see every post.");
        if (toggle.isSelected() != on) {
            toggle.set(on, animate);
            feed.setOn(on, animate);
        }
        paint(hiddenTab, "Hidden " + hidden, showHidden, art.out);
        paint(shownTab, "Shown " + shown, !showHidden, art.kept);

        list.removeAllViews();
        if (chosen.isEmpty()) {
            TextView none = text(all.isEmpty() ? "Posts appear here as your feed loads, with what was decided and why." : showHidden ? "Nothing was hidden yet." : "Nothing got through yet.", 14, art.soft, false);
            none.setPadding(art.px(4), art.px(4), art.px(4), 0);
            list.addView(none);
        }
        int late = 0;
        for (int i = 0; i < Math.min(chosen.size(), 60); i++) {
            Entry e = chosen.get(i);
            boolean fresh = seen.add(e.id + e.at + e.verdict) && animate;
            View v = entry(e, fresh);
            list.addView(v, below(i == 0 ? 0 : 8));
            if (fresh && i < 12) {
                v.setAlpha(0);
                v.setTranslationY(art.px(22));
                v.setScaleX(.96f);
                v.setScaleY(.96f);
                v.animate().alpha(1).translationY(0).scaleX(1).scaleY(1).setStartDelay(35L * late++).setDuration(440).setInterpolator(new OvershootInterpolator(1.3f));
            }
        }
    }

    private void paint(TextView tab, String label, boolean chosen, int accent) {
        tab.setText(label);
        tab.setSelected(chosen);
        tab.setTextColor(chosen ? art.bg : art.soft);
        ((GradientDrawable) ((RippleDrawable) tab.getBackground()).getDrawable(0)).setColor(chosen ? accent : art.card);
    }

    private View entry(Entry e, boolean fresh) {
        LinearLayout c = card();
        c.setPadding(art.px(16), art.px(14), art.px(12), art.px(14));
        LinearLayout top = row();
        TextView who = text(e.author.isEmpty() ? "@" + e.handle : e.author, 14, art.ink, true);
        who.setSingleLine();
        who.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(who, new LinearLayout.LayoutParams(-2, -2));
        TextView at = text((e.author.isEmpty() || e.handle.isEmpty() ? "" : "@" + e.handle + ", ") + (System.currentTimeMillis() - e.at < DateUtils.MINUTE_IN_MILLIS ? "just now"
                : DateUtils.getRelativeTimeSpanString(e.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)), 12, art.soft, false);
        at.setSingleLine();
        at.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(0, -2, 1);
        ap.leftMargin = art.px(8);
        top.addView(at, ap);
        c.addView(top);
        TextView body = text(e.text.isEmpty() ? "No text" : e.text, 15, e.text.isEmpty() ? art.soft : art.ink, false);
        body.setMaxLines(4);
        body.setEllipsize(TextUtils.TruncateAt.END);
        c.addView(body, below(4));
        if (!e.byUser) {
            LinearLayout lines = column();
            meters(lines, e, fresh);
            if (lines.getChildCount() > 0) c.addView(lines, below(4));
        }
        if (e.problem != null) c.addView(text(e.problem, 13, art.soft, false), below(6));

        LinearLayout foot = row();
        boolean hidden = e.verdict == Entry.HIDDEN;
        String label = e.byUser ? (hidden ? "Hidden by you" : "Shown by you") : e.verdict == Entry.OPEN ? "Not decided, shown"
                : hidden ? (e.unwanted() ? "Hidden, you don’t want this" : "Hidden, not what you asked for") : "Shown";
        TextView why = text(label, 13, hidden ? art.out : e.verdict == Entry.OPEN ? art.soft : art.kept, true);
        foot.addView(why, new LinearLayout.LayoutParams(0, -2, 1));
        TextView other = button(hidden ? "Show it" : "Hide it", false);
        other.setOnClickListener(v -> {
            Store.override(e.id, hidden);
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            c.animate().alpha(0).scaleX(.92f).scaleY(.92f).translationX(art.px(hidden ? 60 : -60)).setStartDelay(0).setDuration(200).withEndAction(() -> refresh(true));
        });
        foot.addView(other);
        c.addView(foot, below(8));
        // the last post of a conversation is the one that was meant
        String id = e.id.substring(e.id.lastIndexOf('-') + 1);
        GradientDrawable mask = shape(0xFFFFFFFF, 22);
        c.setForeground(new RippleDrawable(ColorStateList.valueOf(Art.alpha(art.ink, .08f)), null, mask));
        c.setOnClickListener(v -> open(Uri.parse("https://x.com/i/status/" + id), true));
        return c;
    }

    private void open(Uri uri, boolean here) {
        Intent i = new Intent(Intent.ACTION_VIEW, uri);
        if (here) i.setPackage(getPackageName());
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            if (here) open(uri, false);
        }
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

    private EditText field(String hint, boolean single, int accent) {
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
            a.addUpdateListener(x -> d.setStroke(art.px(2), Art.alpha(accent, (float) x.getAnimatedValue())));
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
}
