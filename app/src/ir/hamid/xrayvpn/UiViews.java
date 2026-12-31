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
import java.util.Random;

/**
 * v2.7 violet-glass design views, all hand-drawn (no raster assets):
 * mountain hero backdrop, glossy hexagonal power button, exit-country
 * flag circle, speed gauge, page illustrations and small indicators.
 * State palettes: 0 disconnected (violet), 1 connecting (blue),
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

    static Path hexPath(float cx, float cy, float r, float corner) {
        Path p = new Path();
        float[] xs = new float[6], ys = new float[6];
        for (int i = 0; i < 6; i++) {
            double a = Math.toRadians(60 * i - 90);
            xs[i] = cx + r * (float) Math.cos(a);
            ys[i] = cy + r * (float) Math.sin(a);
        }
        for (int i = 0; i < 6; i++) {
            int prev = (i + 5) % 6, next = (i + 1) % 6;
            float x1 = xs[i] + (xs[prev] - xs[i]) * corner;
            float y1 = ys[i] + (ys[prev] - ys[i]) * corner;
            float x2 = xs[i] + (xs[next] - xs[i]) * corner;
            float y2 = ys[i] + (ys[next] - ys[i]) * corner;
            if (i == 0) p.moveTo(x1, y1); else p.lineTo(x1, y1);
            p.quadTo(xs[i], ys[i], x2, y2);
        }
        p.close();
        return p;
    }

    /** Mountain/valley hero: gradient sky, stars, layered snowy ridges,
     *  mist, a winding valley road and a fade into the page background. */
    public static class HeroView extends View {
        private int state = STATE_OFF;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public HeroView(Context ctx) {
            super(ctx);
            setImportantForAccessibility(
                    IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        public void setState(int s) {
            if (s != state) { state = s; invalidate(); }
        }

        private int[] palette() {
            // skyTop, skyMid, horizon, ridgeFar, ridgeMid, ridgeNear, snow
            switch (state) {
                case STATE_ON:
                    return new int[]{0xFF03130F, 0xFF06382C, 0xFF0E7A63,
                            0xFF0B4A3E, 0xFF07332B, 0xFF041D18, 0xFFBFF5E6};
                case STATE_CONNECTING:
                    return new int[]{0xFF020A1C, 0xFF0A2A5E, 0xFF1D5FA8,
                            0xFF123A6E, 0xFF0A2748, 0xFF05162B, 0xFFCFE9FF};
                default:
                    return new int[]{0xFF080A14, 0xFF2A1650, 0xFF6D3BD1,
                            0xFF3B2270, 0xFF241447, 0xFF120A28, 0xFFE3D7FF};
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            int[] pal = palette();
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(0, 0, 0, h * 0.72f,
                    new int[]{pal[0], pal[1], pal[2]},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, paint);
            paint.setShader(null);

            // stars
            Random rnd = new Random(42);
            paint.setColor(Color.WHITE);
            for (int i = 0; i < 70; i++) {
                float x = rnd.nextFloat() * w;
                float y = rnd.nextFloat() * h * 0.42f;
                paint.setAlpha(40 + rnd.nextInt(120));
                c.drawCircle(x, y, 0.8f + rnd.nextFloat() * 1.4f, paint);
            }
            paint.setAlpha(255);

            // horizon glow behind the button
            Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
            float gx = w / 2f, gy = h * 0.52f, gr = w * 0.75f;
            int glowColor = Color.argb(90, Color.red(pal[2]),
                    Color.green(pal[2]), Color.blue(pal[2]));
            glow.setShader(new RadialGradient(gx, gy, gr,
                    glowColor, Color.TRANSPARENT, Shader.TileMode.CLAMP));
            c.drawCircle(gx, gy, gr, glow);

            // orbit ring with two sparkles
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.2f);
            paint.setColor(Color.argb(70, 255, 255, 255));
            RectF orbit = new RectF(w * 0.06f, h * 0.30f, w * 0.94f, h * 0.58f);
            c.drawOval(orbit, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(220, 255, 255, 255));
            c.drawCircle(w * 0.185f, h * 0.355f, 3f, paint);
            c.drawCircle(w * 0.815f, h * 0.525f, 3f, paint);

            ridge(c, w, h, 0.60f, 0.16f, pal[3], pal[6], 7, 0.55f);
            mist(c, w, h, 0.70f, pal[2]);
            ridge(c, w, h, 0.72f, 0.20f, pal[4], pal[6], 13, 0.4f);
            mist(c, w, h, 0.82f, pal[2]);

            // valley road glow
            Path road = new Path();
            road.moveTo(w * 0.485f, h * 0.78f);
            road.cubicTo(w * 0.46f, h * 0.86f, w * 0.56f, h * 0.90f,
                    w * 0.50f, h * 1.0f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(w * 0.012f);
            paint.setColor(Color.argb(70, Color.red(pal[6]),
                    Color.green(pal[6]), Color.blue(pal[6])));
            c.drawPath(road, paint);

            ridge(c, w, h, 0.86f, 0.17f, pal[5], pal[6], 29, 0.22f);

            // fade into page background
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(0, h * 0.62f, 0, h,
                    Color.TRANSPARENT, Color.parseColor("#0B0714"),
                    Shader.TileMode.CLAMP));
            c.drawRect(0, h * 0.62f, w, h, paint);
            paint.setShader(null);
        }

        private void mist(Canvas c, int w, int h, float yFrac, int tint) {
            Paint m = new Paint(Paint.ANTI_ALIAS_FLAG);
            m.setShader(new RadialGradient(w / 2f, h * yFrac, w * 0.62f,
                    Color.argb(52, Color.red(tint), Color.green(tint),
                            Color.blue(tint)),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP));
            c.save();
            c.scale(1f, 0.16f, w / 2f, h * yFrac);
            c.drawCircle(w / 2f, h * yFrac, w * 0.62f, m);
            c.restore();
        }

        /** One mountain ridge: peaks high at the edges, valley in the
         *  middle, snow strokes near the summits. */
        private void ridge(Canvas c, int w, int h, float baseFrac,
                           float ampFrac, int color, int snow, int seed,
                           float snowAlpha) {
            Random rnd = new Random(seed);
            int n = 26;
            float[] xs = new float[n + 1], ys = new float[n + 1];
            for (int i = 0; i <= n; i++) {
                float t = i / (float) n;
                xs[i] = t * w;
                float edge = (float) Math.pow(Math.abs(t - 0.5f) * 2f, 1.7);
                float jag = 0.45f + rnd.nextFloat() * 0.55f;
                ys[i] = h * baseFrac - h * ampFrac * edge * jag
                        - h * 0.02f * rnd.nextFloat();
            }
            Path p = new Path();
            p.moveTo(0, h);
            p.lineTo(xs[0], ys[0]);
            for (int i = 1; i <= n; i++) p.lineTo(xs[i], ys[i]);
            p.lineTo(w, h);
            p.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(0, h * (baseFrac - ampFrac),
                    0, h, lighten(color, 26), color, Shader.TileMode.CLAMP));
            c.drawPath(p, paint);
            paint.setShader(null);
            // snow caps: short bright strokes below high summits
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(Math.max(2f, w * 0.006f));
            paint.setColor(Color.argb((int) (255 * snowAlpha),
                    Color.red(snow), Color.green(snow), Color.blue(snow)));
            for (int i = 1; i < n; i++) {
                if (ys[i] < ys[i - 1] && ys[i] < ys[i + 1]
                        && ys[i] < h * (baseFrac - ampFrac * 0.45f)) {
                    float drop = h * 0.035f;
                    c.drawLine(xs[i], ys[i] + 2f, xs[i] - w * 0.028f,
                            ys[i] + drop, paint);
                    c.drawLine(xs[i], ys[i] + 2f, xs[i] + w * 0.028f,
                            ys[i] + drop, paint);
                }
            }
        }

        private int lighten(int color, int amt) {
            return Color.rgb(
                    Math.min(255, Color.red(color) + amt),
                    Math.min(255, Color.green(color) + amt),
                    Math.min(255, Color.blue(color) + amt));
        }
    }

    /** Glossy hexagonal power button with state colors and a rotating
     *  progress arc while connecting. */
    public static class HexPowerView extends View {
        private int state = STATE_OFF;
        private float progress = -1f;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public HexPowerView(Context ctx) { super(ctx); }

        public void setState(int s, float prog) {
            state = s;
            progress = prog;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float r = Math.min(w, h) * 0.44f;
            int accent = accentFor(state);
            int deep, mid, edge;
            switch (state) {
                case STATE_ON:
                    deep = 0xFF03211B; mid = 0xFF0A4A3E; edge = 0xFF2FE6C8;
                    break;
                case STATE_CONNECTING:
                    deep = 0xFF04122E; mid = 0xFF0E3570; edge = 0xFF6EC3FF;
                    break;
                default:
                    deep = 0xFF1B0B38; mid = 0xFF3D1A7A; edge = 0xFFB79CFF;
            }
            // outer glow
            Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
            glow.setShader(new RadialGradient(cx, cy, r * 1.45f,
                    Color.argb(state == STATE_OFF ? 70 : 110,
                            Color.red(edge), Color.green(edge), Color.blue(edge)),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r * 1.45f, glow);

            Path hex = hexPath(cx, cy, r, 0.16f);
            // body gradient
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                    new int[]{mid, deep, mid}, new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP));
            c.drawPath(hex, paint);
            paint.setShader(null);
            // glossy top-left sheen, clipped to the hexagon
            c.save();
            c.clipPath(hex);
            Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
            sheen.setShader(new RadialGradient(cx - r * 0.55f, cy - r * 0.75f,
                    r * 1.15f, Color.argb(120, 255, 255, 255),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP));
            c.drawCircle(cx - r * 0.55f, cy - r * 0.75f, r * 1.15f, sheen);
            Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
            shade.setShader(new LinearGradient(0, cy, 0, cy + r,
                    Color.TRANSPARENT, Color.argb(120, 0, 0, 0),
                    Shader.TileMode.CLAMP));
            c.drawRect(cx - r, cy, cx + r, cy + r, shade);
            c.restore();
            // gradient edge (two passes: soft wide, bright thin)
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setShader(new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                    new int[]{Color.WHITE, edge, mid, edge},
                    new float[]{0f, 0.35f, 0.7f, 1f}, Shader.TileMode.CLAMP));
            paint.setStrokeWidth(r * 0.075f);
            paint.setAlpha(90);
            c.drawPath(hex, paint);
            paint.setAlpha(255);
            paint.setStrokeWidth(r * 0.045f);
            c.drawPath(hex, paint);
            paint.setShader(null);
            // inner hairline
            paint.setStrokeWidth(Math.max(1f, r * 0.012f));
            paint.setColor(Color.argb(70, 255, 255, 255));
            c.drawPath(hexPath(cx, cy, r * 0.88f, 0.16f), paint);

            // connecting progress arc around the hexagon
            if (state == STATE_CONNECTING) {
                RectF ring = new RectF(cx - r * 1.13f, cy - r * 1.13f,
                        cx + r * 1.13f, cy + r * 1.13f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth(r * 0.035f);
                paint.setColor(Color.argb(60, Color.red(edge),
                        Color.green(edge), Color.blue(edge)));
                c.drawArc(ring, 0f, 360f, false, paint);
                float frac = progress >= 0 ? Math.max(0.08f, progress) : 0.25f;
                paint.setColor(edge);
                c.drawArc(ring, -90f, 360f * frac, false, paint);
                float a = (System.currentTimeMillis() % 1400) / 1400f * 360f;
                paint.setColor(Color.WHITE);
                c.drawArc(ring, a, 42f, false, paint);
                postInvalidateDelayed(50);
            }

            // power glyph with glow
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(r * 0.085f);
            paint.setColor(Color.WHITE);
            paint.setShadowLayer(r * 0.09f, 0, 0, accent);
            RectF arc = new RectF(cx - r * 0.34f, cy - r * 0.20f,
                    cx + r * 0.34f, cy + r * 0.48f);
            c.drawArc(arc, -55f, 290f, false, paint);
            c.drawLine(cx, cy - r * 0.46f, cx, cy + r * 0.02f, paint);
            paint.clearShadowLayer();
        }
    }


    // ---------- v4.1 home: exact preview.html rendering ----------

    /** Preview page background: radial-gradient(ellipse at 50% 24%,
     *  #302054 0%, #15132a 37%, #0b0c16 72%). The centre tint adapts
     *  subtly to connection state (blue connecting, teal-dark on). */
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
            // v5.0: light hero on light theme (owner request);
            // dark/AMOLED keep the exact preview gradient.
            int centre = Theme.light
                    ? (state == STATE_ON ? Color.parseColor("#CDEEE2")
                            : state == STATE_CONNECTING
                                    ? Color.parseColor("#D3E6FA")
                                    : Color.parseColor("#E2D8FA"))
                    : state == STATE_ON ? Color.parseColor("#0F3D33")
                    : state == STATE_CONNECTING
                            ? Color.parseColor("#1D2F57")
                            : Color.parseColor("#302054");
            int mid = Theme.light ? Color.parseColor("#EFEAFB")
                    : Color.parseColor("#15132A");
            int edgeC = Theme.light ? Color.parseColor("#F4F5FB")
                    : Color.parseColor("#0B0C16");
            float cx = w / 2f, cy = h * 0.24f;
            float r = (float) Math.hypot(w / 2f, Math.max(cy, h - cy));
            paint.setShader(new RadialGradient(cx, cy, r,
                    new int[]{centre, mid, edgeC, edgeC},
                    new float[]{0f, 0.37f, 0.72f, 1f},
                    Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
        }
    }

    /** Preview mountains: the three layered paths of preview.html
     *  (viewBox 390x170, preserveAspectRatio="none", opacity .65). */
    public static class MountainsView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        public MountainsView(Context ctx) {
            super(ctx);
            setImportantForAccessibility(
                    IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        private Path poly(float sx, float sy, float[][] pts) {
            Path p = new Path();
            p.moveTo(pts[0][0] * sx, pts[0][1] * sy);
            for (int i = 1; i < pts.length; i++)
                p.lineTo(pts[i][0] * sx, pts[i][1] * sy);
            return p;
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            float sx = getWidth() / 390f, sy = getHeight() / 170f;
            if (sx == 0 || sy == 0) return;
            c.saveLayerAlpha(0, 0, getWidth(), getHeight(), 166);
            // back layer, vertical gradient #7953b0 -> #10101c
            Path back = poly(sx, sy, new float[][]{{0,27},{26,39},{48,65},
                    {68,56},{113,91},{146,99},{184,121},{220,98},{246,105},
                    {283,72},{312,77},{351,31},{367,40},{390,17},{390,170},
                    {0,170}});
            back.close();
            paint.setStyle(Paint.Style.FILL);
            // v5.0 light theme: pale violet ridges on the light sky.
            paint.setShader(new LinearGradient(0, 0, 0, getHeight(),
                    Color.parseColor(Theme.light ? "#B79AFF" : "#7953B0"),
                    Color.parseColor(Theme.light ? "#E7DEFF" : "#10101C"),
                    Shader.TileMode.CLAMP));
            c.drawPath(back, paint);
            paint.setShader(null);
            // middle layer #171429 (light: #CDBBF5)
            Path mid = poly(sx, sy, new float[][]{{0,64},{45,80},{67,76},
                    {108,106},{139,110},{184,141},{250,112},{282,102},
                    {303,88},{336,87},{390,43},{390,170},{0,170}});
            mid.close();
            paint.setColor(Color.parseColor(
                    Theme.light ? "#CDBBF5" : "#171429"));
            c.drawPath(mid, paint);
            // ridge highlight stroke #b899ed
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, sx));
            paint.setColor(Color.parseColor(
                    Theme.light ? "#8B5CF6" : "#B899ED"));
            c.drawPath(poly(sx, sy, new float[][]{{0,27},{26,39},{48,65},
                    {68,56},{113,91}}), paint);
            c.drawPath(poly(sx, sy, new float[][]{{283,72},{312,77},
                    {351,31},{367,40},{390,17}}), paint);
            // front layer #10101d (light: #B79AFF)
            Path front = poly(sx, sy, new float[][]{{0,94},{52,114},
                    {86,110},{146,141},{202,153},{261,132},{301,121},
                    {341,99},{390,85},{390,170},{0,170}});
            front.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.parseColor(
                    Theme.light ? "#A78BFA" : "#10101D"));
            c.drawPath(front, paint);
            c.restore();
        }
    }

    /** Preview brand mark: hex outline + power glyph, stroke
     *  #ba9aff (viewBox 28x32), drawn at 26x29dp by the caller. */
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
            float sx = getWidth() / 28f, sy = getHeight() / 32f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(1.8f * sx);
            paint.setColor(Theme.heroViolet());
            Path hex = new Path();
            hex.moveTo(14 * sx, 2 * sy);
            hex.lineTo(26 * sx, 9 * sy);
            hex.lineTo(26 * sx, 23 * sy);
            hex.lineTo(14 * sx, 30 * sy);
            hex.lineTo(2 * sx, 23 * sy);
            hex.lineTo(2 * sx, 9 * sy);
            hex.close();
            c.drawPath(hex, paint);
            c.drawLine(14 * sx, 8 * sy, 14 * sx, 16 * sy, paint);
            // M10 12 a6 6 0 1 0 8 0 : centre (14, 16.47), r 6
            RectF arc = new RectF(8 * sx, 10.47f * sy, 20 * sx, 22.47f * sy);
            Path p = new Path();
            p.moveTo(10 * sx, 12 * sy);
            p.arcTo(arc, 228.2f, -276.4f);
            c.drawPath(p, paint);
        }
    }

    /** Preview glass hex power button (viewBox 160x174, shown at
     *  148x158dp): radial glass fill, gradient hex edge, inner
     *  hairline, white power glyph, soft violet drop glow. Edge and
     *  glyph tint adapt to state; connecting adds a progress arc. */
    public static class PreviewPowerView extends View {
        private int state = STATE_OFF;
        private float progress = -1f;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        public PreviewPowerView(Context ctx) {
            super(ctx);
            // v4.5 a11y: main connect button; MainActivity sets
            // its contentDescription per state.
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
            float sx = getWidth() / 160f, sy = getHeight() / 174f;
            if (sx == 0 || sy == 0) return;
            float u = Math.min(sx, sy);
            // exact preview hex path (rounded corners via quads)
            Path hex = new Path();
            hex.moveTo(73 * sx, 9 * sy);
            hex.quadTo(80 * sx, 5 * sy, 87 * sx, 9 * sy);
            hex.lineTo(144 * sx, 42 * sy);
            hex.quadTo(151 * sx, 46 * sy, 151 * sx, 54 * sy);
            hex.lineTo(151 * sx, 120 * sy);
            hex.quadTo(151 * sx, 128 * sy, 144 * sx, 132 * sy);
            hex.lineTo(87 * sx, 165 * sy);
            hex.quadTo(80 * sx, 169 * sy, 73 * sx, 165 * sy);
            hex.lineTo(16 * sx, 132 * sy);
            hex.quadTo(9 * sx, 128 * sy, 9 * sx, 120 * sy);
            hex.lineTo(9 * sx, 54 * sy);
            hex.quadTo(9 * sx, 46 * sy, 16 * sx, 42 * sy);
            hex.close();
            int glow = state == STATE_ON ? Color.argb(0x55, 0x35, 0xE9, 0xBB)
                    : state == STATE_CONNECTING
                            ? Color.argb(0x55, 0x55, 0xB8, 0xFF)
                            : Color.argb(0x55, 0x99, 0x66, 0xFF);
            // glass fill: radial #372358 -> #17122e (state-tinted)
            int glassIn = Theme.light
                    ? (state == STATE_ON ? Color.parseColor("#D9F5EA")
                            : state == STATE_CONNECTING
                                    ? Color.parseColor("#DCEEFF")
                                    : Color.parseColor("#EDE6FF"))
                    : state == STATE_ON ? Color.parseColor("#0E3A30")
                    : state == STATE_CONNECTING
                            ? Color.parseColor("#17315E")
                            : Color.parseColor("#372358");
            int glassOut = Theme.light
                    ? (state == STATE_ON ? Color.parseColor("#B7E8D4")
                            : state == STATE_CONNECTING
                                    ? Color.parseColor("#B9D9F7")
                                    : Color.parseColor("#D8C8FF"))
                    : state == STATE_ON ? Color.parseColor("#0A1F1B")
                    : state == STATE_CONNECTING
                            ? Color.parseColor("#0D1830")
                            : Color.parseColor("#17122E");
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new RadialGradient(80 * sx, 87 * sy,
                    84 * u, glassIn, glassOut, Shader.TileMode.CLAMP));
            paint.setShadowLayer(25 * u, 0, 0, glow);
            c.drawPath(hex, paint);
            paint.clearShadowLayer();
            paint.setShader(null);
            // gradient edge, stroke 5: #f0dcff/.35 #9362ef/.7 #53378d/#caadff
            int[] edge = state == STATE_ON
                    ? new int[]{Color.parseColor("#D9FFF3"),
                            Color.parseColor("#35E9BB"),
                            Color.parseColor("#177A63"),
                            Color.parseColor("#9FF5DE")}
                    : state == STATE_CONNECTING
                    ? new int[]{Color.parseColor("#E3F2FF"),
                            Color.parseColor("#55B8FF"),
                            Color.parseColor("#2456A8"),
                            Color.parseColor("#A9D8FF")}
                    : new int[]{Color.parseColor("#F0DCFF"),
                            Color.parseColor("#9362EF"),
                            Color.parseColor("#53378D"),
                            Color.parseColor("#CAADFF")};
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(5 * u);
            paint.setShader(new LinearGradient(9 * sx, 5 * sy,
                    128 * sx, 174 * sy, edge,
                    new float[]{0f, 0.35f, 0.7f, 1f},
                    Shader.TileMode.CLAMP));
            c.drawPath(hex, paint);
            paint.setShader(null);
            // inner hairline M80 17L142 53V121L80 157 18 121V53Z
            Path inner = new Path();
            inner.moveTo(80 * sx, 17 * sy);
            inner.lineTo(142 * sx, 53 * sy);
            inner.lineTo(142 * sx, 121 * sy);
            inner.lineTo(80 * sx, 157 * sy);
            inner.lineTo(18 * sx, 121 * sy);
            inner.lineTo(18 * sx, 53 * sy);
            inner.close();
            paint.setStrokeWidth(1.5f * u);
            paint.setColor(Theme.light
                    ? Color.argb(90, 0x6D, 0x3B, 0xD1)
                    : Color.argb(59, 0xBD, 0x9B, 0xFF));
            c.drawPath(inner, paint);
            // power glyph, stroke 6 round: M80 52V85, M62 65a30 30 0 1 0 36 0
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(6 * u);
            paint.setColor(Theme.light
                    ? Theme.heroTxt() : Color.parseColor("#E8DCFF"));
            c.drawLine(80 * sx, 52 * sy, 80 * sx, 85 * sy, paint);
            RectF arc = new RectF(50 * sx, 59 * sy, 110 * sx, 119 * sy);
            Path glyph = new Path();
            glyph.moveTo(62 * sx, 65 * sy);
            glyph.arcTo(arc, 233.13f, -286.26f);
            c.drawPath(glyph, paint);
            // connecting: progress arc just inside the hex edge
            if (state == STATE_CONNECTING) {
                RectF ring = new RectF(24 * sx, 31 * sy, 136 * sx, 143 * sy);
                paint.setStrokeWidth(3.5f * u);
                paint.setColor(Color.argb(70, 0x55, 0xB8, 0xFF));
                c.drawArc(ring, 0f, 360f, false, paint);
                float frac = progress >= 0
                        ? Math.max(0.08f, Math.min(1f, progress)) : 0.25f;
                paint.setColor(Color.parseColor("#55B8FF"));
                c.drawArc(ring, -90f, 360f * frac, false, paint);
                float a = (System.currentTimeMillis() % 1400) / 1400f * 360f;
                paint.setColor(Color.WHITE);
                c.drawArc(ring, a, 42f, false, paint);
                postInvalidateDelayed(50);
            }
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
                    // globe on violet tile
                    paint.setStyle(Paint.Style.FILL);
                    paint.setShader(new LinearGradient(l, t, l + d, t + d,
                            0xFF2A1B4E, 0xFF17102E, Shader.TileMode.CLAMP));
                    c.drawRect(l, t, l + d, t + d, paint);
                    paint.setShader(null);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(Math.max(1.6f, r * 0.07f));
                    paint.setColor(0xFFB79CFF);
                    c.drawCircle(cx, cy, r * 0.58f, paint);
                    c.drawOval(new RectF(cx - r * 0.27f, cy - r * 0.58f,
                            cx + r * 0.27f, cy + r * 0.58f), paint);
                    c.drawLine(cx - r * 0.58f, cy, cx + r * 0.58f, cy, paint);
            }
            c.restore();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, r * 0.04f));
            paint.setColor(Color.argb(90, 255, 255, 255));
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
        private int color = 0xFFB79CFF;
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

    /** Radio circle (v4.1 preview): flat lilac fill with a dark
     *  check when selected, thin gray ring otherwise. */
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
                paint.setColor(Color.parseColor("#A27AFF"));
                c.drawCircle(cx, cy, r, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1.5f, r * 0.16f));
                paint.setColor(Color.parseColor("#AC88FF"));
                c.drawCircle(cx, cy, r - paint.getStrokeWidth() / 2f, paint);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setStrokeWidth(Math.max(1.6f, r * 0.20f));
                paint.setColor(Color.parseColor("#1B1234"));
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

    /** Speed gauge: log-scale arc 0..1000 Mbps, teal→blue→violet. */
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
            paint.setStrokeWidth(r * 0.055f);
            paint.setColor(Theme.gaugeTrack());
            paint.setShader(null);
            c.drawArc(arc, start, sweep, false, paint);
            // ticks + labels
            double[] marks = {0, 5, 10, 25, 50, 100, 200, 500, 1000};
            String[] labels = {"0", "5", "10", "25", "50", "100", "200", "500", "1k"};
            paint.setTextAlign(Paint.Align.CENTER);
            for (int i = 0; i < marks.length; i++) {
                double a = Math.toRadians(start + sweep * frac(marks[i]));
                float x1 = cx + (float) Math.cos(a) * r * 0.90f;
                float y1 = cy + (float) Math.sin(a) * r * 0.90f;
                float x2 = cx + (float) Math.cos(a) * r * 0.82f;
                float y2 = cy + (float) Math.sin(a) * r * 0.82f;
                paint.setStrokeWidth(r * 0.012f);
                paint.setColor(Theme.gaugeTick());
                c.drawLine(x1, y1, x2, y2, paint);
                float lx = cx + (float) Math.cos(a) * r * 0.70f;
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
                float x1 = cx + (float) Math.cos(a) * r * 0.90f;
                float y1 = cy + (float) Math.sin(a) * r * 0.90f;
                float x2 = cx + (float) Math.cos(a) * r * 0.85f;
                float y2 = cy + (float) Math.sin(a) * r * 0.85f;
                c.drawLine(x1, y1, x2, y2, paint);
            }
            // value arc with gradient + glow
            float f = frac(value);
            if (f > 0.001f) {
                paint.setStrokeWidth(r * 0.055f);
                paint.setShader(new android.graphics.SweepGradient(cx, cy,
                        new int[]{0xFF2FE6C8, 0xFF38BDF8, 0xFF8B5CF6, 0xFFC4A8FF},
                        new float[]{0f, 0.4f, 0.75f, 1f}));
                paint.setShadowLayer(r * 0.05f, 0, 0, 0xFF8B5CF6);
                c.drawArc(arc, start, sweep * f, false, paint);
                paint.clearShadowLayer();
                paint.setShader(null);
                double a = Math.toRadians(start + sweep * f);
                float dx = cx + (float) Math.cos(a) * r;
                float dy = cy + (float) Math.sin(a) * r;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFFB79CFF);
                c.drawCircle(dx, dy, r * 0.045f, paint);
                paint.setColor(Color.WHITE);
                c.drawCircle(dx, dy, r * 0.028f, paint);
            }
        }
    }

    /** Glossy page illustrations: chip / book / folder / shield / key /
     *  cards, drawn in the violet glass style. kind: 0 chip, 1 book,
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
                    new int[]{0xFFB79CFF, 0xFF7C3AED, 0xFF3D1A7A},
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
            paint.setColor(Color.argb(160, 220, 200, 255));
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
                    Color.argb(70, 139, 92, 246), Color.TRANSPARENT,
                    Shader.TileMode.CLAMP));
            c.drawCircle(w / 2f, h / 2f, Math.min(w, h) * 0.55f, glow);
            switch (kind) {
                case 0: { // chip with bolt, slight tilt
                    c.save();
                    c.rotate(-10f, w / 2f, h / 2f);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(3.4f * u);
                    paint.setStrokeCap(Paint.Cap.ROUND);
                    paint.setColor(0xFF9D7BFF);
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
                    paint.setShadowLayer(6 * u, 0, 0, 0xFFC4A8FF);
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
                    paint.setColor(Color.argb(90, 183, 156, 255));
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
                    paint.setColor(Color.argb(200, 230, 220, 255));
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
                            ox + 92 * u, oy + 88 * u, 0xFFC4A8FF, 0xFF7C3AED,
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
                    paint.setShadowLayer(6 * u, 0, 0, 0xFFC4A8FF);
                    c.drawPath(pulse, paint);
                    paint.clearShadowLayer();
                    break;
                }
                case 4: { // hex key
                    c.save();
                    c.rotate(38f, w / 2f, h / 2f);
                    Path head = hexPath(ox + 50 * u, oy + 30 * u, 19 * u, 0.22f);
                    glossy(c, head, ox + 31 * u, oy + 11 * u, ox + 69 * u, oy + 49 * u);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(0xFF14092B);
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
                    paint.setColor(0xFFC4A8FF);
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
            paint.setColor(0xFFC4A8FF);
            paint.setShadowLayer(w * 0.02f, 0, 0, 0xFF8B5CF6);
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
            paint.setColor(0xFFE9DEFF);
            paint.setShadowLayer(w * 0.03f, 0, 0, 0xFFB79CFF);
            c.drawLine(w * 0.04f, y, w * 0.96f, y, paint);
            paint.clearShadowLayer();
            // violet wash above the line
            Paint wash = new Paint(Paint.ANTI_ALIAS_FLAG);
            wash.setShader(new LinearGradient(0, Math.max(0, y - h * 0.4f), 0, y,
                    Color.TRANSPARENT, Color.argb(46, 139, 92, 246),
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
