package relevance.feed;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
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
        bg = dark ? 0xFF000000 : 0xFFF2F4F7;
        card = dark ? 0xFF14171B : 0xFFFFFFFF;
        field = dark ? 0xFF1F242A : 0xFFEDF0F4;
        ink = dark ? 0xFFF2F4F7 : 0xFF0F1419;
        soft = dark ? 0xFF98A2AD : 0xFF56626D;
        line = dark ? 0xFF2C333B : 0xFFD9DEE4;
        kept = dark ? 0xFF6CC4FF : 0xFF0A6EBD;
        out = dark ? 0xFFFF8896 : 0xFFC22E4C;
        onKept = dark ? 0xFF03253B : 0xFFFFFFFF;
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
        float u = s / 48f;
        p.setColor(0xFF0B2A40);
        g.drawCircle(s / 2f, s / 2f, s / 2f, p);
        p.setColor(0xFF6CC4FF);
        g.drawRoundRect(new RectF(12 * u, 11 * u, 36 * u, 19 * u), 3 * u, 3 * u, p);
        g.drawRoundRect(new RectF(12 * u, 29 * u, 36 * u, 37 * u), 3 * u, 3 * u, p);
        p.setColor(0xFFFF8896);
        g.drawRoundRect(new RectF(12 * u, 23 * u, 36 * u, 25 * u), u, u, p);
        return b;
    }

    /**
     * Posts travel through a light. The ones that fit light up, the others are pressed flat and turn to dust,
     * and the posts behind them move up, so that no gap stays: what the filter does to the feed.
     */
    static final class Feed extends View {
        private static final class Post {
            float w, open = 1, tint, words[];
            boolean fits, judged;
            int face;
        }

        private static final class Dust {
            float x, y, vx, vy, life = 1, size;
        }

        private final Art art;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        /** From right to left. */
        private final List<Post> posts = new ArrayList<>();
        private final List<Dust> dust = new ArrayList<>();
        private final Random random = new Random(11);
        private float head, on, target, flash, hit;
        private long last;
        private Shader sheen, halo;

        Feed(Context c, Art art) {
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
            halo = new RadialGradient(0, 0, 1, new int[]{alpha(art.kept, .55f), alpha(art.kept, .18f), alpha(art.kept, 0)}, new float[]{0, .45f, 1}, Shader.TileMode.CLAMP);
            posts.clear();
            dust.clear();
            head = w + art.px(20);
            for (float x = head; x > -art.px(80); ) {
                Post p = post();
                x -= p.w + art.px(10);
                if (x + p.w / 2 > w * .56f) {
                    p.judged = p.fits = true;
                    p.tint = on;
                }
                posts.add(p);
            }
        }

        private Post post() {
            Post p = new Post();
            p.w = art.px(74 + random.nextInt(26));
            p.fits = random.nextFloat() < .55f;
            p.words = new float[]{.55f + random.nextFloat() * .4f, .8f + random.nextFloat() * .2f, .3f + random.nextFloat() * .5f};
            p.face = random.nextInt(3);
            return p;
        }

        @Override
        protected void onDraw(Canvas g) {
            long now = System.nanoTime();
            float dt = last == 0 ? 0 : Math.min(.05f, (now - last) / 1e9f);
            last = now;
            boolean move = ValueAnimator.areAnimatorsEnabled();
            on += (target - on) * (move ? Math.min(1, dt * 6) : 1);
            flash = move ? Math.max(0, flash - dt * 1.3f) : 0;
            hit = Math.max(0, hit - dt * 2.4f);
            int w = getWidth(), h = getHeight();
            float beam = w * .56f, tall = h * .56f;

            // behind the posts: the light
            float glow = art.px(64) + art.px(70) * flash + art.px(10) * hit;
            paint.setShader(halo);
            paint.setAlpha(Math.round(255 * Math.min(1, .5f * on + .5f * flash + .2f * hit * on)));
            g.save();
            g.translate(beam, h / 2f);
            g.scale(glow, h * .5f);
            g.drawCircle(0, 0, 1, paint);
            g.restore();
            paint.setShader(null);
            paint.setAlpha(255);

            if (move) head += art.px(30) * dt;
            float right = head;
            for (int i = 0; i < posts.size(); i++) {
                Post p = posts.get(i);
                float wide = p.w * p.open, left = right - wide, middle = left + wide / 2;
                if (!p.judged && middle > beam) {
                    p.judged = true;
                    if (on < .5f) p.fits = true;
                    else if (p.fits) hit = 1;
                    else burst(middle, h / 2f, tall);
                }
                if (p.judged && !p.fits && move) p.open = Math.max(0, p.open - dt * (.6f + 3.4f * (1.05f - p.open)));
                if (p.judged && p.fits) p.tint += ((on > .5f ? 1 : 0) - p.tint) * Math.min(1, dt * 7);
                draw(g, p, left, right, h / 2f, tall, w, beam);
                right = left - art.px(10) * p.open;
            }
            while (!posts.isEmpty() && head - posts.get(0).w * posts.get(0).open > w + art.px(20)) {
                Post gone = posts.remove(0);
                head -= (gone.w + art.px(10)) * gone.open;
            }
            for (int i = posts.size() - 1; i > 0; i--) if (posts.get(i).open <= 0) posts.remove(i);
            while (right > -art.px(110)) {
                Post p = post();
                posts.add(p);
                right -= p.w + art.px(10);
            }

            for (int i = dust.size() - 1; i >= 0; i--) {
                Dust d = dust.get(i);
                d.life -= dt * 1.2f;
                if (d.life <= 0) {
                    dust.remove(i);
                    continue;
                }
                d.vy += art.px(70) * dt;
                d.x += d.vx * dt;
                d.y += d.vy * dt;
                paint.setColor(alpha(art.out, d.life * d.life));
                g.drawCircle(d.x, d.y, d.size * d.life, paint);
            }

            float half = h * (.2f + .24f * on), t = art.px(1.5f) + art.px(1) * hit;
            r.set(beam - t, h / 2f - half, beam + t, h / 2f + half);
            paint.setColor(mix(art.line, art.kept, on));
            if (on > .5f) paint.setShader(sheen);
            g.drawRoundRect(r, t, t, paint);
            paint.setShader(null);
            if (move && isShown()) postInvalidateOnAnimation();
        }

        private void burst(float x, float y, float tall) {
            for (int i = 0; i < 16; i++) {
                Dust d = new Dust();
                d.x = x + (random.nextFloat() - .5f) * art.px(22);
                d.y = y + (random.nextFloat() - .5f) * tall;
                d.vx = (random.nextFloat() - .35f) * art.px(70);
                d.vy = (random.nextFloat() - .75f) * art.px(70);
                d.size = art.px(1.4f) + random.nextFloat() * art.px(1.8f);
                dust.add(d);
            }
        }

        private void draw(Canvas g, Post p, float left, float right, float y, float tall, int w, float beam) {
            if (right - left < 1) return;
            float edge = Math.max(0, Math.min(1, Math.min(right / art.px(70), (w - left) / art.px(70))));
            boolean out = p.judged && !p.fits;
            float h = tall * (out ? .3f + .7f * p.open : 1), a = edge * (out ? Math.min(1, p.open * 1.6f) : 1);
            int body = mix(art.card, art.kept, p.tint * (art.dark ? .22f : .14f));
            if (out) body = mix(art.out, art.card, p.open * .5f);
            r.set(left, y - h / 2, right, y + h / 2);
            paint.setColor(alpha(body, a));
            float round = Math.min(art.px(12), (right - left) / 2);
            g.drawRoundRect(r, round, round, paint);
            if (p.open < .7f) return;
            float detail = a * Math.min(1, (p.open - .7f) / .3f), pad = art.px(11), in = left + pad, width = right - left - 2 * pad, top = y - h / 2 + pad;
            int word = mix(art.dark ? 0xFF4A545E : 0xFFC3CBD3, art.kept, p.tint);
            paint.setColor(alpha(word, detail));
            float face = art.px(7);
            if (p.face == 0) {
                r.set(in, top, in + 2 * face, top + 2 * face);
                g.drawRoundRect(r, art.px(4), art.px(4), paint);
            } else g.drawCircle(in + face, top + face, face, paint);
            line(g, in + 2 * face + art.px(6), top + face, (width - 2 * face - art.px(6)) * p.words[0]);
            paint.setColor(alpha(word, detail * .6f));
            float gap = art.px(10), from = top + 2 * face + art.px(11);
            for (int i = 1; i < 3; i++) if (from + (i - 1) * gap < y + h / 2 - art.px(6)) line(g, in, from + (i - 1) * gap, width * p.words[i]);
        }

        private void line(Canvas g, float x, float y, float length) {
            float t = art.px(2);
            r.set(x, y - t, x + length, y + t);
            g.drawRoundRect(r, t, t, paint);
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

    /** How well a post fits a description, on a line from "not at all" to "fully". */
    static final class Meter extends View {
        private final Art art;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float value, shown;
        private int color;

        Meter(Context c, Art art) {
            super(c);
            this.art = art;
        }

        void set(double v, int color, boolean animate) {
            this.color = color;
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
            paint.setColor(color);
            g.drawRoundRect(r, b, b, paint);
            paint.setColor(art.soft);
            g.drawRect(w / 2 - art.dp / 2, y - art.px(4), w / 2 + art.dp / 2, y + art.px(4), paint);
        }
    }
}
