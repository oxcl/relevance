package relevance.history;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Colors, the icon, and the drawing at the top of the screen. */
final class Art {
    final int bg, card, field, ink, soft, line, kept, out, onKept;
    final boolean dark;
    final float dp;

    Art(Context c) {
        dark = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        dp = c.getResources().getDisplayMetrics().density;
        bg = dark ? 0xFF0D0F10 : 0xFFF3F4EF;
        card = dark ? 0xFF171A1B : 0xFFFFFFFF;
        field = dark ? 0xFF202425 : 0xFFF0F1EB;
        ink = dark ? 0xFFF1F3EE : 0xFF14181A;
        soft = dark ? 0xFF9BA39F : 0xFF5C6562;
        line = dark ? 0xFF2B3031 : 0xFFE0E2DA;
        kept = dark ? 0xFF5BE3A1 : 0xFF0B8F57;
        out = dark ? 0xFFFF8A65 : 0xFFC8431B;
        onKept = dark ? 0xFF06251A : 0xFFFFFFFF;
    }

    int px(float v) {
        return Math.round(v * dp);
    }

    static int alpha(int color, float a) {
        return Color.argb(Math.round(Math.max(0, Math.min(1, a)) * 255), Color.red(color), Color.green(color), Color.blue(color));
    }

    static int mix(int a, int b, float t) {
        return Color.argb(255, Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t), Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    static Bitmap icon(Context c) {
        int s = Math.round(48 * c.getResources().getDisplayMetrics().density);
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas g = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFF10291F);
        g.drawCircle(s / 2f, s / 2f, s / 2f, p);
        float u = s / 48f;
        p.setColor(0xFF5BE3A1);
        g.drawRoundRect(new RectF(22.5f * u, 11 * u, 25.5f * u, 37 * u), 1.5f * u, 1.5f * u, p);
        g.drawRoundRect(new RectF(29 * u, 19.5f * u, 39 * u, 28.5f * u), 2.5f * u, 2.5f * u, p);
        p.setColor(0xFF8A9691);
        g.drawRoundRect(new RectF(9 * u, 19.5f * u, 19 * u, 28.5f * u), 2.5f * u, 2.5f * u, p);
        return b;
    }

    /** Videos drift towards a gate. The ones that fit go through, the others drop out of the picture. */
    static final class Gate extends View {
        private static final class Card {
            float x, y, vy, turn, spin, fade = 1, size;
            boolean fits, passed;
            float tint;
        }

        private final Art art;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final List<Card> cards = new ArrayList<>();
        private final Random random = new Random(7);
        private final RectF r = new RectF();
        private final Path play = new Path();
        private long last;
        private float on, target, flash, next;
        private Shader sheen;

        Gate(Context c, Art art) {
            super(c);
            this.art = art;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setOn(boolean v, boolean animate) {
            target = v ? 1 : 0;
            if (!animate) on = target;
            else flash = 1;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            sheen = new LinearGradient(0, 0, 0, h, new int[]{alpha(art.kept, 0), art.kept, alpha(art.kept, 0)}, new float[]{0, .5f, 1}, Shader.TileMode.CLAMP);
            cards.clear();
            for (float x = w * .02f; x < w; x += art.px(70)) {
                Card k = card(x);
                if (x > w * .6f) {
                    k.passed = true;
                    k.fits = true;
                    k.tint = on;
                }
                cards.add(k);
            }
        }

        private Card card(float x) {
            Card k = new Card();
            k.x = x;
            k.size = .8f + random.nextFloat() * .45f;
            k.y = getHeight() * (.28f + random.nextFloat() * .44f);
            k.fits = random.nextFloat() < .55f;
            return k;
        }

        @Override
        protected void onDraw(Canvas g) {
            long now = System.nanoTime();
            float dt = last == 0 ? 0 : Math.min(.05f, (now - last) / 1e9f);
            last = now;
            boolean move = ValueAnimator.areAnimatorsEnabled();
            on += (target - on) * (move ? Math.min(1, dt * 6) : 1);
            flash = move ? Math.max(0, flash - dt * 1.4f) : 0;
            int w = getWidth(), h = getHeight();
            float gate = w * .58f;

            if (move) step(dt, w, h, gate);
            for (Card k : cards) draw(g, k);

            float half = h * (.18f + .26f * on);
            paint.setShader(null);
            paint.setColor(alpha(art.kept, .10f * on + .25f * flash));
            float glow = art.px(16) + art.px(46) * flash;
            r.set(gate - glow, h / 2f - half, gate + glow, h / 2f + half);
            g.drawRoundRect(r, glow, glow, paint);
            float t = art.px(1.6f);
            r.set(gate - t, h / 2f - half, gate + t, h / 2f + half);
            paint.setColor(mix(art.line, art.kept, on));
            if (on > .5f) paint.setShader(sheen);
            g.drawRoundRect(r, t, t, paint);
            paint.setShader(null);
            if (move && isShown()) postInvalidateOnAnimation();
        }

        private void step(float dt, int w, int h, float gate) {
            next -= dt;
            if (next <= 0) {
                cards.add(card(-art.px(40)));
                next = 1.05f + random.nextFloat() * .5f;
            }
            for (int i = cards.size() - 1; i >= 0; i--) {
                Card k = cards.get(i);
                if (!k.passed && k.x > gate - art.px(18)) {
                    k.passed = true;
                    if (on < .5f) k.fits = true;
                    else if (!k.fits) {
                        k.vy = -art.px(26);
                        k.spin = 40 + random.nextFloat() * 50;
                    } else flash = Math.max(flash, .35f);
                }
                if (k.passed && !k.fits) {
                    k.vy += art.px(260) * dt;
                    k.y += k.vy * dt;
                    k.turn += k.spin * dt;
                    k.x -= art.px(14) * dt;
                    k.fade -= dt * 1.1f;
                } else k.x += art.px(38) * dt * k.size;
                if (k.passed && k.fits) k.tint += ((on > .5f ? 1 : 0) - k.tint) * Math.min(1, dt * 5);
                if (k.x > w + art.px(50) || k.fade <= 0) cards.remove(i);
            }
        }

        private void draw(Canvas g, Card k) {
            float cw = art.px(44) * k.size, ch = cw * 9 / 16;
            int body = mix(art.dark ? 0xFF343A3B : 0xFFCFD3CB, art.kept, k.tint);
            if (k.passed && !k.fits) body = art.out;
            float edge = Math.min(1, Math.min(k.x + art.px(40), getWidth() + art.px(20) - k.x) / art.px(70));
            float a = k.fade * Math.max(0, edge);
            g.save();
            g.translate(k.x, k.y);
            g.rotate(k.turn);
            paint.setColor(alpha(body, a * (.55f + .45f * k.size / 1.25f)));
            r.set(-cw / 2, -ch / 2, cw / 2, ch / 2);
            g.drawRoundRect(r, art.px(5), art.px(5), paint);
            float s = ch * .2f;
            play.rewind();
            play.moveTo(-s * .7f, -s);
            play.lineTo(s, 0);
            play.lineTo(-s * .7f, s);
            play.close();
            paint.setColor(alpha(art.card, a * .9f));
            g.drawPath(play, paint);
            g.restore();
        }
    }

    /** A switch that belongs to this screen. */
    static final class Toggle extends View {
        private final Art art;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float t;
        private boolean on;
        private ValueAnimator run;

        Toggle(Context c, Art art) {
            super(c);
            this.art = art;
            setClickable(true);
            setFocusable(true);
        }

        void set(boolean v, boolean animate) {
            on = v;
            setSelected(v);
            if (run != null) run.cancel();
            if (!animate) {
                t = v ? 1 : 0;
                invalidate();
                return;
            }
            run = ValueAnimator.ofFloat(t, v ? 1 : 0);
            run.setDuration(420);
            run.setInterpolator(new android.view.animation.OvershootInterpolator(1.6f));
            run.addUpdateListener(a -> {
                t = (float) a.getAnimatedValue();
                invalidate();
            });
            run.start();
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo i) {
            super.onInitializeAccessibilityNodeInfo(i);
            i.setClassName("android.widget.Switch");
            i.setCheckable(true);
            i.setChecked(on);
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(art.px(64), art.px(48));
        }

        @Override
        protected void onDraw(Canvas g) {
            float c = Math.max(0, Math.min(1, t)), h = art.px(34), top = (getHeight() - h) / 2f, w = getWidth();
            r.set(0, top, w, top + h);
            paint.setColor(mix(art.line, art.kept, c));
            g.drawRoundRect(r, h / 2, h / 2, paint);
            float pad = art.px(4), d = h - 2 * pad, press = isPressed() ? art.px(5) : 0;
            float x = pad + (w - 2 * pad - d) * t;
            r.set(x - press * c, top + pad, x + d + press * (1 - c), top + pad + d);
            paint.setColor(mix(art.dark ? art.ink : 0xFFFFFFFF, art.onKept, c));
            g.drawRoundRect(r, d / 2, d / 2, paint);
        }

        @Override
        protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }
    }

    /** How sure Clef was, on a line from "doesn't fit" to "fits". */
    static final class Meter extends View {
        private final Art art;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float value, shown;

        Meter(Context c, Art art) {
            super(c);
            this.art = art;
        }

        void set(double v, boolean animate) {
            value = (float) v;
            if (!animate) {
                shown = value;
                invalidate();
                return;
            }
            ValueAnimator a = ValueAnimator.ofFloat(0, value);
            a.setDuration(800);
            a.setInterpolator(new android.view.animation.DecelerateInterpolator(2.4f));
            a.addUpdateListener(x -> {
                shown = (float) x.getAnimatedValue();
                invalidate();
            });
            a.start();
        }

        @Override
        protected void onDraw(Canvas g) {
            float w = getWidth(), h = getHeight(), b = art.px(4), y = h / 2f;
            r.set(0, y - b / 2, w, y + b / 2);
            paint.setColor(art.line);
            g.drawRoundRect(r, b, b, paint);
            r.set(0, y - b / 2, Math.max(b, w * shown), y + b / 2);
            paint.setColor(value >= .5 ? art.kept : art.out);
            g.drawRoundRect(r, b, b, paint);
            paint.setColor(art.soft);
            g.drawRect(w / 2 - art.dp / 2, y - art.px(4), w / 2 + art.dp / 2, y + art.px(4), paint);
        }
    }
}
