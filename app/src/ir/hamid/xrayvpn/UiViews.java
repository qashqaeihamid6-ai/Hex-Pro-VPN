package ir.hamid.xrayvpn;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import java.util.Locale;

/**
 * v6.0 clean navy design views, all hand-drawn (no raster assets;
 * owner reference used for style/ideas only): soft gray-blue home
 * backdrop, circular power button with a thick navy ring,
 * exit-country flag circle, thick-arc speed gauge, page
 * illustrations and small indicators.
 * State palettes: 0 disconnected (navy), 1 connecting (blue),
 * 2 connected (teal).
 */
public class UiViews {

    public static final int STATE_OFF = 0;
    public static final int STATE_CONNECTING = 1;
    public static final int STATE_ON = 2;

    public static int accentFor(int state) {
        // Theme-aware (v4.6): darker accents on the light nav.
        switch (state) {
            case STATE_ON: return Theme.teal();
            case STATE_CONNECTING: return Theme.blue();
            default: return Theme.violet();
        }
    }

    // ---------- v6.0 home: clean navy / white cards ----------

    /** Home backdrop: soft gray-blue gradient (deep navy on dark /
     *  AMOLED) with one large pale disc behind the power circle,
     *  echoing the reference kit's soft arc shape. The disc tint
     *  shifts subtly with connection state. */
    public static class PreviewBgView extends View {
        private int state = STATE_OFF;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        public PreviewBgView(Context ctx) {
            super(ctx);
            setImportantForAccessibility(
                    IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        public void setState(int s) {
            if (s != state) { state = s; invalidate(); }
        }
        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(0, 0, 0, h,
                    Theme.bgTop(), Theme.bg(), Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
            // large soft disc low-centre, behind the power circle
            int disc = state == STATE_ON ? Theme.pillGoodBg()
                    : state == STATE_CONNECTING
                            ? Theme.accentSoft() : Theme.powerHalo();
            paint.setColor(disc);
            float r = w * 0.72f;
            c.drawCircle(w / 2f, h * 0.86f, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, w * 0.003f));
            paint.setColor(Theme.border());
            c.drawCircle(w / 2f, h * 0.86f, r, paint);
        }
    }

    /** Brand mark: thick navy ring + power glyph (v6.0), drawn at
     *  about 28x28dp by the caller. */
    public static class BrandLogoView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        public BrandLogoView(Context ctx) {
            super(ctx);
            setImportantForAccessibility(
                    IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float r = Math.min(w, h) * 0.42f;
            // faint hexagon outline behind the ring (brand mark,
            // matching the v6.0 launcher icon)
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, r * 0.07f));
            paint.setColor(Theme.border());
            Path hex = new Path();
            for (int i = 0; i < 6; i++) {
                double a = Math.toRadians(60 * i - 90);
                float x = cx + (float) (r * 1.16 * Math.cos(a));
                float y = cy + (float) (r * 1.16 * Math.sin(a));
                if (i == 0) hex.moveTo(x, y); else hex.lineTo(x, y);
            }
            hex.close();
            c.drawPath(hex, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(Math.max(2f, r * 0.30f));
            paint.setColor(Theme.heroViolet());
            c.drawCircle(cx, cy, r, paint);
            paint.setStrokeWidth(Math.max(1.6f, r * 0.20f));
            paint.setColor(Theme.powerFace());
            // glyph cut into the ring's inner face colour is not
            // visible on the page bg, so draw it in ring colour
            // on a face disc first.
            paint.setStyle(Paint.Style.FILL);
            c.drawCircle(cx, cy, r * 0.72f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(Theme.heroViolet());
            RectF arc = new RectF(cx - r * 0.34f, cy - r * 0.22f,
                    cx + r * 0.34f, cy + r * 0.46f);
            c.drawArc(arc, -55f, 290f, false, paint);
            c.drawLine(cx, cy - r * 0.48f, cx, cy + r * 0.02f, paint);
        }
    }

    /** Circular power button (v6.0 reference style): white face,
     *  thick navy ring, navy power glyph. Connecting swaps the
     *  ring for a pale track + blue progress arc with a moving
     *  dash; connected turns ring/glyph deep teal. */
    public static class PreviewPowerView extends View {
        private int state = STATE_OFF;
        private float progress = -1f;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        public PreviewPowerView(Context ctx) {
            super(ctx);
            // Main connect button; MainActivity sets its
            // contentDescription per state.
            setFocusable(true);
            setImportantForAccessibility(
                    IMPORTANT_FOR_ACCESSIBILITY_YES);
        }
        public void setState(int s, float prog) {
            state = s;
            progress = prog;
            invalidate();
        }
        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            float cx = w / 2f, cy = h / 2f;
            float r = Math.min(w, h) * 0.46f;
            float ringW = r * 0.30f; // thick navy ring
            // soft shadow under the face
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Theme.powerFace());
            paint.setShadowLayer(r * 0.10f, 0, r * 0.04f,
                    Color.argb(Theme.light ? 42 : 120, 0x1B, 0x2A, 0x4A));
            c.drawCircle(cx, cy, r, paint);
            paint.clearShadowLayer();
            // ring (or pale track while connecting)
            RectF ring = new RectF(cx - r + ringW / 2f,
                    cy - r + ringW / 2f, cx + r - ringW / 2f,
                    cy + r - ringW / 2f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(ringW);
            paint.setStrokeCap(Paint.Cap.ROUND);
            if (state == STATE_CONNECTING) {
                paint.setColor(Theme.powerTrack());
                c.drawArc(ring, 0f, 360f, false, paint);
                float frac = progress >= 0
                        ? Math.max(0.08f, Math.min(1f, progress)) : 0.25f;
                paint.setColor(Theme.powerRing(state));
                c.drawArc(ring, -90f, 360f * frac, false, paint);
                float a = (System.currentTimeMillis() % 1400) / 1400f * 360f;
                paint.setColor(Theme.powerFace());
                c.drawArc(ring, a, 36f, false, paint);
                postInvalidateDelayed(50);
            } else {
                paint.setColor(Theme.powerRing(state));
                c.drawArc(ring, 0f, 360f, false, paint);
            }
            // power glyph
            paint.setStrokeWidth(r * 0.11f);
            paint.setColor(Theme.powerGlyph(state));
            RectF arc = new RectF(cx - r * 0.36f, cy - r * 0.22f,
                    cx + r * 0.36f, cy + r * 0.50f);
            c.drawArc(arc, -55f, 290f, false, paint);
            c.drawLine(cx, cy - r * 0.50f, cx, cy + r * 0.02f, paint);
        }
    }

    /** Exit-country flag in a circle; globe fallback for unknown. */
    public static class FlagView extends View {
        private String code = "";
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public FlagView(Context ctx) {
            super(ctx);
            setImportantForAccessibility(
                    IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        public void setCode(String c) {
            String v = c == null ? "" : c.toUpperCase(Locale.US);
            if (!v.equals(code)) { code = v; invalidate(); }
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f, r = Math.min(w, h) / 2f;
            Path circle = new Path();
            circle.addCircle(cx, cy, r, Path.Direction.CW);
            c.save();
            c.clipPath(circle);
            float l = cx - r, t = cy - r, d = r * 2;
            switch (code) {
                case "NL": stripes(c, l, t, d, true,
                        0xFFAE1C28, 0xFFFFFFFF, 0xFF21468B); break;
                case "DE": stripes(c, l, t, d, true,
                        0xFF000000, 0xFFDD0000, 0xFFFFCC00); break;
                case "FR": stripes(c, l, t, d, false,
                        0xFF0055A4, 0xFFFFFFFF, 0xFFEF4135); break;
                case "IR": stripes(c, l, t, d, true,
                        0xFF239F40, 0xFFFFFFFF, 0xFFDA0000); break;
                case "SE": cross(c, l, t, d, 0xFF006AA7, 0xFFFECC00, 0.36f); break;
                case "CH":
                    fill(c, l, t, d, d, 0xFFDA291C);
                    fill(c, cx - r * 0.16f, cy - r * 0.52f, r * 0.32f, r * 1.04f,
                            0xFFFFFFFF);
                    fill(c, cx - r * 0.52f, cy - r * 0.16f, r * 1.04f, r * 0.32f,
                            0xFFFFFFFF);
                    break;
                case "CA":
                    stripes(c, l, t, d, false, 0xFFFF0000, 0xFFFFFFFF, 0xFFFF0000);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(0xFFFF0000);
                    Path leaf = new Path();
                    leaf.moveTo(cx, cy - r * 0.42f);
                    leaf.lineTo(cx + r * 0.14f, cy - r * 0.1f);
                    leaf.lineTo(cx + r * 0.34f, cy - r * 0.16f);
                    leaf.lineTo(cx + r * 0.2f, cy + r * 0.08f);
                    leaf.lineTo(cx + r * 0.3f, cy + r * 0.3f);
                    leaf.lineTo(cx + r * 0.06f, cy + r * 0.24f);
                    leaf.lineTo(cx + r * 0.05f, cy + r * 0.44f);
                    leaf.lineTo(cx - r * 0.05f, cy + r * 0.44f);
                    leaf.lineTo(cx - r * 0.06f, cy + r * 0.24f);
                    leaf.lineTo(cx - r * 0.3f, cy + r * 0.3f);
                    leaf.lineTo(cx - r * 0.2f, cy + r * 0.08f);
                    leaf.lineTo(cx - r * 0.34f, cy - r * 0.16f);
                    leaf.lineTo(cx - r * 0.14f, cy - r * 0.1f);
                    leaf.close();
                    c.drawPath(leaf, paint);
                    break;
                case "US":
                    for (int i = 0; i < 7; i++) {
                        fill(c, l, t + d * i / 7f, d, d / 7f + 1,
                                i % 2 == 0 ? 0xFFB22234 : 0xFFFFFFFF);
                    }
                    fill(c, l, t, d * 0.52f, d * 0.54f, 0xFF3C3B6E);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(Color.WHITE);
                    for (int row = 0; row < 4; row++) {
                        for (int col = 0; col < 5; col++) {
                            c.drawCircle(l + d * (0.07f + col * 0.1f),
                                    t + d * (0.09f + row * 0.13f), r * 0.035f, paint);
                        }
                    }
                    break;
                case "GB":
                    fill(c, l, t, d, d, 0xFF012169);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(d * 0.18f);
                    paint.setColor(Color.WHITE);
                    c.drawLine(l, t, l + d, t + d, paint);
                    c.drawLine(l + d, t, l, t + d, paint);
                    paint.setStrokeWidth(d * 0.07f);
                    paint.setColor(0xFFC8102E);
                    c.drawLine(l, t, l + d, t + d, paint);
                    c.drawLine(l + d, t, l, t + d, paint);
                    fill(c, cx - d * 0.17f, t, d * 0.34f, d, Color.WHITE);
                    fill(c, l, cy - d * 0.17f, d, d * 0.34f, Color.WHITE);
                    fill(c, cx - d * 0.1f, t, d * 0.2f, d, 0xFFC8102E);
                    fill(c, l, cy - d * 0.1f, d, d * 0.2f, 0xFFC8102E);
                    break;
                default:
                    // globe on navy tile
                    paint.setStyle(Paint.Style.FILL);
                    paint.setShader(new LinearGradient(l, t, l + d, t + d,
                            0xFF33507F, Theme.NAVY, Shader.TileMode.CLAMP));
                    c.drawRect(l, t, l + d, t + d, paint);
                    paint.setShader(null);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(Math.max(1.6f, r * 0.07f));
                    paint.setColor(0xFFDCE5F2);
                    c.drawCircle(cx, cy, r * 0.58f, paint);
                    c.drawOval(new RectF(cx - r * 0.27f, cy - r * 0.58f,
                            cx + r * 0.27f, cy + r * 0.58f), paint);
                    c.drawLine(cx - r * 0.58f, cy, cx + r * 0.58f, cy, paint);
            }
            c.restore();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, r * 0.04f));
            paint.setColor(Theme.border());
            c.drawCircle(cx, cy, r - paint.getStrokeWidth() / 2f, paint);
        }

        private void fill(Canvas c, float x, float y, float w, float h, int color) {
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(null);
            paint.setColor(color);
            c.drawRect(x, y, x + w, y + h, paint);
        }

        private void stripes(Canvas c, float l, float t, float d,
                             boolean horizontal, int a, int b, int cc) {
            int[] colors = {a, b, cc};
            for (int i = 0; i < 3; i++) {
                if (horizontal) fill(c, l, t + d * i / 3f, d, d / 3f + 1, colors[i]);
                else fill(c, l + d * i / 3f, t, d / 3f + 1, d, colors[i]);
            }
        }

        private void cross(Canvas c, float l, float t, float d,
                           int bg, int fg, float xFrac) {
            fill(c, l, t, d, d, bg);
            fill(c, l + d * xFrac - d * 0.09f, t, d * 0.18f, d, fg);
            fill(c, l, t + d * 0.41f, d, d * 0.18f, fg);
        }
    }

    /** Signal bars (4) tinted by state. */
    public static class SignalView extends View {
        private int color = Theme.NAVY;
        private int level = 0;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public SignalView(Context ctx) {
            super(ctx);
            setImportantForAccessibility(
                    IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        public void set(int lvl, int col) {
            level = lvl; color = col; invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            float bw = w / 7f;
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < 4; i++) {
                float bh = h * (0.3f + 0.23f * i);
                paint.setColor(i < level ? color
                        : Color.argb(70, Color.red(color), Color.green(color),
                        Color.blue(color)));
                RectF bar = new RectF(i * bw * 1.8f, h - bh,
                        i * bw * 1.8f + bw, h);
                c.drawRoundRect(bar, bw / 2f, bw / 2f, paint);
            }
        }
    }

    /** Radio circle (v6.0): flat navy fill with a white check
     *  when selected, thin gray-blue ring otherwise. */
    public static class RadioView extends View {
        private boolean selected;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public RadioView(Context ctx, boolean sel) {
            super(ctx);
            setImportantForAccessibility(
                    IMPORTANT_FOR_ACCESSIBILITY_NO);
            selected = sel;
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float r = Math.min(cx, cy) - 1f;
            if (selected) {
                paint.setStyle(Paint.Style.FILL);
                paint.setShader(null);
                paint.setColor(Theme.violetDeep());
                c.drawCircle(cx, cy, r, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1.5f, r * 0.16f));
                paint.setColor(Theme.violetDeep());
                c.drawCircle(cx, cy, r - paint.getStrokeWidth() / 2f, paint);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setStrokeWidth(Math.max(1.6f, r * 0.20f));
                paint.setColor(Color.WHITE);
                Path tick = new Path();
                tick.moveTo(cx - r * 0.42f, cy + r * 0.02f);
                tick.lineTo(cx - r * 0.12f, cy + r * 0.34f);
                tick.lineTo(cx + r * 0.46f, cy - r * 0.32f);
                c.drawPath(tick, paint);
            } else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setShader(null);
                paint.setStrokeWidth(Math.max(1.4f, r * 0.14f));
                paint.setColor(Theme.radioRing());
                c.drawCircle(cx, cy, r - paint.getStrokeWidth() / 2f, paint);
            }
        }
    }

    /** Speed gauge: log-scale arc 0..1000 Mbps, thick navy arc
     *  on a pale gray-blue track (v6.0 reference style). */
    public static class GaugeView extends View {
        private double value = 0;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public GaugeView(Context ctx) {
            super(ctx);
            setImportantForAccessibility(
                    IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        public void setValue(double v) {
            value = Math.max(0, v);
            invalidate();
        }

        static float frac(double mbps) {
            if (mbps <= 0) return 0f;
            double f = Math.log10(1 + mbps) / 3.0; // 1000 -> 1
            return (float) Math.min(1.0, f);
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h * 0.56f;
            float r = Math.min(w * 0.44f, h * 0.52f);
            RectF arc = new RectF(cx - r, cy - r, cx + r, cy + r);
            float start = 135f, sweep = 270f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            // track
            paint.setStrokeWidth(r * 0.13f);
            paint.setColor(Theme.gaugeTrack());
            paint.setShader(null);
            c.drawArc(arc, start, sweep, false, paint);
            // ticks + labels
            double[] marks = {0, 5, 10, 25, 50, 100, 200, 500, 1000};
            String[] labels = {"0", "5", "10", "25", "50", "100", "200", "500", "1k"};
            paint.setTextAlign(Paint.Align.CENTER);
            for (int i = 0; i < marks.length; i++) {
                double a = Math.toRadians(start + sweep * frac(marks[i]));
                float x1 = cx + (float) Math.cos(a) * r * 0.84f;
                float y1 = cy + (float) Math.sin(a) * r * 0.90f;
                float x2 = cx + (float) Math.cos(a) * r * 0.78f;
                float y2 = cy + (float) Math.sin(a) * r * 0.82f;
                paint.setStrokeWidth(r * 0.012f);
                paint.setColor(Theme.gaugeTick());
                c.drawLine(x1, y1, x2, y2, paint);
                float lx = cx + (float) Math.cos(a) * r * 0.66f;
                float ly = cy + (float) Math.sin(a) * r * 0.70f;
                paint.setStyle(Paint.Style.FILL);
                paint.setTextSize(r * 0.085f);
                paint.setColor(Theme.gaugeLabel());
                c.drawText(labels[i], lx, ly + r * 0.03f, paint);
                paint.setStyle(Paint.Style.STROKE);
            }
            // minor ticks
            paint.setStrokeWidth(r * 0.007f);
            paint.setColor(Theme.gaugeMinor());
            for (int i = 0; i <= 60; i++) {
                double a = Math.toRadians(start + sweep * i / 60f);
                float x1 = cx + (float) Math.cos(a) * r * 0.84f;
                float y1 = cy + (float) Math.sin(a) * r * 0.90f;
                float x2 = cx + (float) Math.cos(a) * r * 0.80f;
                float y2 = cy + (float) Math.sin(a) * r * 0.85f;
                c.drawLine(x1, y1, x2, y2, paint);
            }
            // value arc: thick navy, easing to blue at the tip
            float f = frac(value);
            if (f > 0.001f) {
                paint.setStrokeWidth(r * 0.13f);
                paint.setShader(new android.graphics.SweepGradient(cx, cy,
                        new int[]{Theme.gaugeArc(), Theme.gaugeArc(),
                                Theme.gaugeArcEnd()},
                        new float[]{0f, 0.7f, 1f}));
                c.drawArc(arc, start, sweep * f, false, paint);
                paint.setShader(null);
                double a = Math.toRadians(start + sweep * f);
                float dx = cx + (float) Math.cos(a) * r;
                float dy = cy + (float) Math.sin(a) * r;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Theme.gaugeArc());
                c.drawCircle(dx, dy, r * 0.055f, paint);
                paint.setColor(Color.WHITE);
                c.drawCircle(dx, dy, r * 0.028f, paint);
            }
        }
    }

    /** Glossy page illustrations: chip / book / folder / shield / key /
     *  cards, drawn in the navy style. kind: 0 chip, 1 book,
     *  2 folder, 3 shield-pulse, 4 key, 5 cards-link. */
    public static class ArtView extends View {
        private final int kind;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public ArtView(Context ctx, int kind) {
            super(ctx);
            setImportantForAccessibility(
                    IMPORTANT_FOR_ACCESSIBILITY_NO);
            this.kind = kind;
        }

        private void glossy(Canvas c, Path p, float l, float t, float r, float b) {
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(l, t, r, b,
                    new int[]{0xFF4A6FA5, 0xFF24365E, Theme.NAVY},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            c.drawPath(p, paint);
            paint.setShader(null);
            c.save();
            c.clipPath(p);
            Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
            sheen.setShader(new RadialGradient(l + (r - l) * 0.25f,
                    t + (b - t) * 0.1f, (r - l) * 0.9f,
                    Color.argb(110, 255, 255, 255), Color.TRANSPARENT,
                    Shader.TileMode.CLAMP));
            c.drawRect(l, t, r, b, sheen);
            c.restore();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.2f, (r - l) * 0.016f));
            paint.setColor(Color.argb(160, 220, 229, 242));
            c.drawPath(p, paint);
        }

        private Path roundRect(float l, float t, float r, float b, float rad) {
            Path p = new Path();
            p.addRoundRect(new RectF(l, t, r, b), rad, rad, Path.Direction.CW);
            return p;
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            float u = Math.min(w, h) / 100f;
            float ox = (w - 100 * u) / 2f, oy = (h - 100 * u) / 2f;
            // soft glow
            Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
            glow.setShader(new RadialGradient(w / 2f, h / 2f, Math.min(w, h) * 0.55f,
                    Color.argb(46, 27, 42, 74), Color.TRANSPARENT,
                    Shader.TileMode.CLAMP));
            c.drawCircle(w / 2f, h / 2f, Math.min(w, h) * 0.55f, glow);
            switch (kind) {
                case 0: { // chip with bolt, slight tilt
                    c.save();
                    c.rotate(-10f, w / 2f, h / 2f);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(3.4f * u);
                    paint.setStrokeCap(Paint.Cap.ROUND);
                    paint.setColor(0xFF4A6FA5);
                    for (float t : new float[]{34, 50, 66}) {
                        c.drawLine(ox + t * u, oy + 14 * u, ox + t * u, oy + 26 * u, paint);
                        c.drawLine(ox + t * u, oy + 74 * u, ox + t * u, oy + 86 * u, paint);
                        c.drawLine(ox + 14 * u, oy + t * u, ox + 26 * u, oy + t * u, paint);
                        c.drawLine(ox + 74 * u, oy + t * u, ox + 86 * u, oy + t * u, paint);
                    }
                    glossy(c, roundRect(ox + 24 * u, oy + 24 * u, ox + 76 * u,
                            oy + 76 * u, 12 * u), ox + 24 * u, oy + 24 * u,
                            ox + 76 * u, oy + 76 * u);
                    Path bolt = new Path();
                    bolt.moveTo(ox + 55 * u, oy + 32 * u);
                    bolt.lineTo(ox + 40 * u, oy + 54 * u);
                    bolt.lineTo(ox + 49 * u, oy + 54 * u);
                    bolt.lineTo(ox + 45 * u, oy + 70 * u);
                    bolt.lineTo(ox + 61 * u, oy + 47 * u);
                    bolt.lineTo(ox + 52 * u, oy + 47 * u);
                    bolt.close();
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(Color.WHITE);
                    paint.setShadowLayer(6 * u, 0, 0, 0xFF33507F);
                    c.drawPath(bolt, paint);
                    paint.clearShadowLayer();
                    c.restore();
                    break;
                }
                case 1: { // open book
                    Path left = new Path();
                    left.moveTo(ox + 50 * u, oy + 28 * u);
                    left.cubicTo(ox + 40 * u, oy + 20 * u, ox + 24 * u, oy + 18 * u,
                            ox + 14 * u, oy + 22 * u);
                    left.lineTo(ox + 14 * u, oy + 76 * u);
                    left.cubicTo(ox + 26 * u, oy + 71 * u, ox + 42 * u, oy + 72 * u,
                            ox + 50 * u, oy + 80 * u);
                    left.close();
                    Path right = new Path();
                    right.moveTo(ox + 50 * u, oy + 28 * u);
                    right.cubicTo(ox + 60 * u, oy + 20 * u, ox + 76 * u, oy + 18 * u,
                            ox + 86 * u, oy + 22 * u);
                    right.lineTo(ox + 86 * u, oy + 76 * u);
                    right.cubicTo(ox + 74 * u, oy + 71 * u, ox + 58 * u, oy + 72 * u,
                            ox + 50 * u, oy + 80 * u);
                    right.close();
                    glossy(c, left, ox + 14 * u, oy + 18 * u, ox + 50 * u, oy + 80 * u);
                    glossy(c, right, ox + 50 * u, oy + 18 * u, ox + 86 * u, oy + 80 * u);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(2.4f * u);
                    paint.setStrokeCap(Paint.Cap.ROUND);
                    paint.setColor(Color.argb(170, 255, 255, 255));
                    for (int i = 0; i < 3; i++) {
                        float y = 38 + i * 11;
                        c.drawLine(ox + 22 * u, oy + y * u, ox + 42 * u,
                                oy + (y - 2) * u, paint);
                        c.drawLine(ox + 58 * u, oy + (y - 2) * u, ox + 78 * u,
                                oy + y * u, paint);
                    }
                    break;
                }
                case 2: { // folder with plus badge + orbit
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(1.4f * u);
                    paint.setColor(Color.argb(90, 74, 111, 165));
                    c.save();
                    c.rotate(-14f, w / 2f, h / 2f);
                    c.drawOval(new RectF(ox + 2 * u, oy + 30 * u, ox + 98 * u,
                            oy + 72 * u), paint);
                    c.restore();
                    Path back = new Path();
                    back.moveTo(ox + 16 * u, oy + 78 * u);
                    back.lineTo(ox + 16 * u, oy + 30 * u);
                    back.quadTo(ox + 16 * u, oy + 22 * u, ox + 24 * u, oy + 22 * u);
                    back.lineTo(ox + 42 * u, oy + 22 * u);
                    back.lineTo(ox + 50 * u, oy + 32 * u);
                    back.lineTo(ox + 78 * u, oy + 32 * u);
                    back.quadTo(ox + 86 * u, oy + 32 * u, ox + 86 * u, oy + 40 * u);
                    back.lineTo(ox + 86 * u, oy + 78 * u);
                    back.close();
                    glossy(c, back, ox + 16 * u, oy + 22 * u, ox + 86 * u, oy + 78 * u);
                    // papers
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(Color.argb(220, 238, 241, 247));
                    c.save();
                    c.rotate(-4f, w / 2f, h / 2f);
                    c.drawRoundRect(new RectF(ox + 30 * u, oy + 30 * u,
                            ox + 74 * u, oy + 66 * u), 4 * u, 4 * u, paint);
                    c.restore();
                    Path front = new Path();
                    front.moveTo(ox + 12 * u, oy + 82 * u);
                    front.lineTo(ox + 20 * u, oy + 46 * u);
                    front.quadTo(ox + 21 * u, oy + 40 * u, ox + 28 * u, oy + 40 * u);
                    front.lineTo(ox + 82 * u, oy + 40 * u);
                    front.quadTo(ox + 89 * u, oy + 40 * u, ox + 88 * u, oy + 47 * u);
                    front.lineTo(ox + 84 * u, oy + 82 * u);
                    front.close();
                    glossy(c, front, ox + 12 * u, oy + 40 * u, ox + 88 * u, oy + 82 * u);
                    // plus badge
                    paint.setStyle(Paint.Style.FILL);
                    paint.setShader(new LinearGradient(ox + 62 * u, oy + 58 * u,
                            ox + 92 * u, oy + 88 * u, 0xFF33507F, Theme.NAVY,
                            Shader.TileMode.CLAMP));
                    c.drawCircle(ox + 77 * u, oy + 73 * u, 15 * u, paint);
                    paint.setShader(null);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(2 * u);
                    paint.setColor(Color.argb(180, 255, 255, 255));
                    c.drawCircle(ox + 77 * u, oy + 73 * u, 15 * u, paint);
                    paint.setStrokeWidth(4.6f * u);
                    paint.setStrokeCap(Paint.Cap.ROUND);
                    paint.setColor(Color.WHITE);
                    c.drawLine(ox + 77 * u, oy + 65 * u, ox + 77 * u, oy + 81 * u, paint);
                    c.drawLine(ox + 69 * u, oy + 73 * u, ox + 85 * u, oy + 73 * u, paint);
                    break;
                }
                case 3: { // shield with pulse
                    Path sh = new Path();
                    sh.moveTo(ox + 50 * u, oy + 10 * u);
                    sh.lineTo(ox + 82 * u, oy + 22 * u);
                    sh.lineTo(ox + 82 * u, oy + 48 * u);
                    sh.cubicTo(ox + 82 * u, oy + 70 * u, ox + 68 * u, oy + 84 * u,
                            ox + 50 * u, oy + 92 * u);
                    sh.cubicTo(ox + 32 * u, oy + 84 * u, ox + 18 * u, oy + 70 * u,
                            ox + 18 * u, oy + 48 * u);
                    sh.lineTo(ox + 18 * u, oy + 22 * u);
                    sh.close();
                    glossy(c, sh, ox + 18 * u, oy + 10 * u, ox + 82 * u, oy + 92 * u);
                    Path pulse = new Path();
                    pulse.moveTo(ox + 28 * u, oy + 50 * u);
                    pulse.lineTo(ox + 42 * u, oy + 50 * u);
                    pulse.lineTo(ox + 48 * u, oy + 36 * u);
                    pulse.lineTo(ox + 55 * u, oy + 64 * u);
                    pulse.lineTo(ox + 60 * u, oy + 50 * u);
                    pulse.lineTo(ox + 72 * u, oy + 50 * u);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(3.6f * u);
                    paint.setStrokeCap(Paint.Cap.ROUND);
                    paint.setStrokeJoin(Paint.Join.ROUND);
                    paint.setColor(Color.WHITE);
                    paint.setShadowLayer(6 * u, 0, 0, 0xFF33507F);
                    c.drawPath(pulse, paint);
                    paint.clearShadowLayer();
                    break;
                }
                case 4: { // round key
                    c.save();
                    c.rotate(38f, w / 2f, h / 2f);
                    Path head = new Path();
                    head.addCircle(ox + 50 * u, oy + 30 * u, 19 * u,
                            Path.Direction.CW);
                    glossy(c, head, ox + 31 * u, oy + 11 * u, ox + 69 * u, oy + 49 * u);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(Theme.bg());
                    c.drawCircle(ox + 50 * u, oy + 30 * u, 6.5f * u, paint);
                    Path shaft = roundRect(ox + 44.5f * u, oy + 44 * u,
                            ox + 55.5f * u, oy + 88 * u, 5 * u);
                    glossy(c, shaft, ox + 44 * u, oy + 44 * u, ox + 56 * u, oy + 88 * u);
                    Path tooth1 = roundRect(ox + 55 * u, oy + 68 * u,
                            ox + 68 * u, oy + 76 * u, 3 * u);
                    glossy(c, tooth1, ox + 55 * u, oy + 68 * u, ox + 68 * u, oy + 76 * u);
                    Path tooth2 = roundRect(ox + 55 * u, oy + 80 * u,
                            ox + 64 * u, oy + 88 * u, 3 * u);
                    glossy(c, tooth2, ox + 55 * u, oy + 80 * u, ox + 64 * u, oy + 88 * u);
                    c.restore();
                    break;
                }
                default: { // stacked cards + link
                    for (int i = 2; i >= 0; i--) {
                        c.save();
                        c.rotate(-8f + i * 5f, w / 2f, h / 2f);
                        float off = i * 6f;
                        glossy(c, roundRect(ox + (18 + off) * u, oy + (26 + off) * u,
                                        ox + (78 + off) * u, oy + (68 + off) * u, 8 * u),
                                ox + 18 * u, oy + 26 * u, ox + 84 * u, oy + 80 * u);
                        c.restore();
                    }
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(Color.argb(200, 255, 255, 255));
                    c.drawRoundRect(new RectF(ox + 34 * u, oy + 46 * u,
                            ox + 46 * u, oy + 56 * u), 2 * u, 2 * u, paint);
                    // link rings
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(4.4f * u);
                    paint.setColor(0xFF4A6FA5);
                    c.save();
                    c.rotate(-45f, ox + 72 * u, oy + 74 * u);
                    c.drawRoundRect(new RectF(ox + 56 * u, oy + 67 * u,
                            ox + 76 * u, oy + 81 * u), 7 * u, 7 * u, paint);
                    c.drawRoundRect(new RectF(ox + 68 * u, oy + 67 * u,
                            ox + 88 * u, oy + 81 * u), 7 * u, 7 * u, paint);
                    c.restore();
                }
            }
        }
    }

    /** Animated scanner frame: corner brackets + moving scan line. */
    public static class ScanFrameView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public ScanFrameView(Context ctx) {
            super(ctx);
            setImportantForAccessibility(
                    IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            float len = Math.min(w, h) * 0.22f;
            float rad = Math.min(w, h) * 0.09f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(Math.max(3f, w * 0.014f));
            paint.setColor(0xFFDCE5F2);
            paint.setShadowLayer(w * 0.02f, 0, 0, 0xFF33507F);
            // four corners
            corner(c, 2, 2, len, rad, 1, 1);
            corner(c, w - 2, 2, len, rad, -1, 1);
            corner(c, 2, h - 2, len, rad, 1, -1);
            corner(c, w - 2, h - 2, len, rad, -1, -1);
            paint.clearShadowLayer();
            // scan line sweeping
            float t = (System.currentTimeMillis() % 2400) / 2400f;
            float y = h * (0.08f + 0.84f * (t < 0.5f ? t * 2 : 2 - t * 2));
            paint.setStrokeWidth(Math.max(2f, w * 0.008f));
            paint.setColor(0xFFFFFFFF);
            paint.setShadowLayer(w * 0.03f, 0, 0, 0xFF4A6FA5);
            c.drawLine(w * 0.04f, y, w * 0.96f, y, paint);
            paint.clearShadowLayer();
            // navy wash above the line
            Paint wash = new Paint(Paint.ANTI_ALIAS_FLAG);
            wash.setShader(new LinearGradient(0, Math.max(0, y - h * 0.4f), 0, y,
                    Color.TRANSPARENT, Color.argb(46, 51, 80, 127),
                    Shader.TileMode.CLAMP));
            c.drawRect(w * 0.03f, Math.max(0, y - h * 0.4f), w * 0.97f, y, wash);
            postInvalidateDelayed(40);
        }

        private void corner(Canvas c, float x, float y, float len, float rad,
                            int sx, int sy) {
            Path p = new Path();
            p.moveTo(x + sx * len, y);
            p.lineTo(x + sx * rad, y);
            p.quadTo(x, y, x, y + sy * rad);
            p.lineTo(x, y + sy * len);
            c.drawPath(p, paint);
        }
    }
}
