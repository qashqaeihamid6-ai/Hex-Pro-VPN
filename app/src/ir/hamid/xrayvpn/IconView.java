package ir.hamid.xrayvpn;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Hand-drawn vector icons (stroke style, one consistent grid) so the UI
 * needs no emoji or raster assets. All glyphs are original simple geometry.
 */
public class IconView extends View {

    public static final int POWER = 0;
    public static final int ENGINE = 1;   // chip
    public static final int GAUGE = 2;    // speed
    public static final int GUIDE = 3;    // book
    public static final int PROFILE = 4;  // person
    public static final int SCAN = 5;     // radar
    public static final int KEY = 6;
    public static final int PING = 7;     // activity pulse
    public static final int DOWNLOAD = 8;
    public static final int UPLOAD = 9;
    public static final int LOCK = 10;
    public static final int SHIELD = 11;
    public static final int BOLT = 12;
    public static final int REFRESH = 13;
    public static final int GLOBE = 14;
    public static final int LAYERS = 15;
    public static final int CHECK = 16;
    public static final int CLOCK = 17;
    public static final int TUNNEL = 18;  // concentric arcs
    public static final int PSIPHON = 19; // spiral swirl
    public static final int LOG = 20;     // list lines
    public static final int HEX = 21;     // Hex brand hexagon + power
    public static final int ORBIT = 22;   // MASQUE orbit ring
    public static final int LINK = 23;    // chained engines (PoW)
    public static final int ROUTE = 24;   // routed through Psiphon
    public static final int SLIDERS = 25; // advanced settings
    public static final int WIFI = 26;
    public static final int ROCKET = 27;
    public static final int INFO = 28;
    public static final int SHARE = 29;   // share nodes
    public static final int COPY = 30;
    public static final int CLIPBOARD = 31;
    public static final int PLUS = 32;
    public static final int CLOSE = 33;
    public static final int CHEV_L = 34;  // chevron toward end (RTL forward)
    public static final int CHEV_R = 35;  // back arrow (RTL)
    public static final int CHEV_D = 36;
    public static final int CHEV_U = 37;
    public static final int PLAY = 38;
    public static final int FLASH = 39;   // flashlight
    public static final int INFINITY = 40;
    public static final int NODES = 41;   // Xray share-nodes
    public static final int QR = 42;
    public static final int LIST = 43;    // log list with chevrons
    public static final int BRACES = 44;  // API { }
    public static final int HEART_SCAN = 45;
    public static final int BOLT_OUTLINE = 46; // preview bolt, stroked
    public static final int SLIDERS2 = 47;     // preview two-line sliders
    public static final int EYE = 48;          // show exit IP (v4.9)
    public static final int EYE_OFF = 49;      // hide exit IP (v4.9)
    public static final int HISTORY = 50;      // clock + rewind (v4.9)

    private int icon;
    private int color;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public IconView(Context ctx, int icon, int color) {
        super(ctx);
        // v4.5 a11y: icons are decorative; the parent button/row
        // carries the contentDescription.
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        this.icon = icon;
        this.color = color;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    public void setIcon(int icon, int color) {
        this.icon = icon;
        this.color = color;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth(), h = getHeight();
        float u = Math.min(w, h) / 24f; // 24-unit grid
        float ox = (w - 24 * u) / 2f, oy = (h - 24 * u) / 2f;
        paint.setColor(color);
        paint.setStrokeWidth(1.8f * u);
        paint.setStyle(Paint.Style.STROKE);
        switch (icon) {
            case POWER:
                c.drawArc(r(ox, oy, u, 5.5f, 6.5f, 18.5f, 19.5f), -55f, 290f, false, paint);
                c.drawLine(ox + 12 * u, oy + 3.5f * u, ox + 12 * u, oy + 11 * u, paint);
                break;
            case ENGINE: // chip with pins
                c.drawRoundRect(r(ox, oy, u, 7, 7, 17, 17), 2 * u, 2 * u, paint);
                c.drawRoundRect(r(ox, oy, u, 10, 10, 14, 14), 1.2f * u, 1.2f * u, paint);
                for (float t : new float[]{9.5f, 12f, 14.5f}) {
                    c.drawLine(ox + t * u, oy + 3.5f * u, ox + t * u, oy + 7 * u, paint);
                    c.drawLine(ox + t * u, oy + 17 * u, ox + t * u, oy + 20.5f * u, paint);
                    c.drawLine(ox + 3.5f * u, oy + t * u, ox + 7 * u, oy + t * u, paint);
                    c.drawLine(ox + 17 * u, oy + t * u, ox + 20.5f * u, oy + t * u, paint);
                }
                break;
            case GAUGE:
                c.drawArc(r(ox, oy, u, 4, 5, 20, 21), 180f, 180f, false, paint);
                c.drawLine(ox + 12 * u, oy + 13 * u, ox + 16.5f * u, oy + 8.5f * u, paint);
                dot(c, ox + 12 * u, oy + 13 * u, 1.6f * u);
                c.drawLine(ox + 4 * u, oy + 18.5f * u, ox + 20 * u, oy + 18.5f * u, paint);
                break;
            case GUIDE: // open book
                Path book = new Path();
                book.moveTo(ox + 12 * u, oy + 6 * u);
                book.cubicTo(ox + 9 * u, oy + 4.2f * u, ox + 5.5f * u, oy + 4 * u,
                        ox + 3.5f * u, oy + 5 * u);
                book.lineTo(ox + 3.5f * u, oy + 18.5f * u);
                book.cubicTo(ox + 6 * u, oy + 17.3f * u, ox + 9.5f * u, oy + 17.5f * u,
                        ox + 12 * u, oy + 19.2f * u);
                book.cubicTo(ox + 14.5f * u, oy + 17.5f * u, ox + 18 * u, oy + 17.3f * u,
                        ox + 20.5f * u, oy + 18.5f * u);
                book.lineTo(ox + 20.5f * u, oy + 5 * u);
                book.cubicTo(ox + 18.5f * u, oy + 4 * u, ox + 15 * u, oy + 4.2f * u,
                        ox + 12 * u, oy + 6 * u);
                book.lineTo(ox + 12 * u, oy + 19.2f * u);
                c.drawPath(book, paint);
                break;
            case PROFILE:
                c.drawCircle(ox + 12 * u, oy + 8.2f * u, 3.6f * u, paint);
                c.drawArc(r(ox, oy, u, 4.5f, 13.5f, 19.5f, 24f), 200f, 140f, false, paint);
                break;
            case SCAN: // radar
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, paint);
                c.drawCircle(ox + 12 * u, oy + 12 * u, 4.8f * u, paint);
                c.drawLine(ox + 12 * u, oy + 12 * u, ox + 18 * u, oy + 6 * u, paint);
                dot(c, ox + 15.8f * u, oy + 9.5f * u, 1.5f * u);
                dot(c, ox + 12 * u, oy + 12 * u, 1.3f * u);
                break;
            case KEY:
                c.drawCircle(ox + 8 * u, oy + 15 * u, 4.6f * u, paint);
                c.drawLine(ox + 11.4f * u, oy + 11.6f * u, ox + 19.5f * u, oy + 3.5f * u, paint);
                c.drawLine(ox + 16.5f * u, oy + 6.5f * u, ox + 19.5f * u, oy + 9.5f * u, paint);
                c.drawLine(ox + 13.8f * u, oy + 9.2f * u, ox + 16.2f * u, oy + 11.6f * u, paint);
                break;
            case PING: // pulse
                Path pulse = new Path();
                pulse.moveTo(ox + 3 * u, oy + 12 * u);
                pulse.lineTo(ox + 8 * u, oy + 12 * u);
                pulse.lineTo(ox + 10.5f * u, oy + 6 * u);
                pulse.lineTo(ox + 13.5f * u, oy + 18 * u);
                pulse.lineTo(ox + 16 * u, oy + 12 * u);
                pulse.lineTo(ox + 21 * u, oy + 12 * u);
                c.drawPath(pulse, paint);
                break;
            case DOWNLOAD:
                c.drawLine(ox + 12 * u, oy + 4 * u, ox + 12 * u, oy + 15 * u, paint);
                Path d = new Path();
                d.moveTo(ox + 6.5f * u, oy + 10.5f * u);
                d.lineTo(ox + 12 * u, oy + 16 * u);
                d.lineTo(ox + 17.5f * u, oy + 10.5f * u);
                c.drawPath(d, paint);
                c.drawLine(ox + 4.5f * u, oy + 20 * u, ox + 19.5f * u, oy + 20 * u, paint);
                break;
            case UPLOAD:
                c.drawLine(ox + 12 * u, oy + 15 * u, ox + 12 * u, oy + 4 * u, paint);
                Path up = new Path();
                up.moveTo(ox + 6.5f * u, oy + 9.5f * u);
                up.lineTo(ox + 12 * u, oy + 4 * u);
                up.lineTo(ox + 17.5f * u, oy + 9.5f * u);
                c.drawPath(up, paint);
                c.drawLine(ox + 4.5f * u, oy + 20 * u, ox + 19.5f * u, oy + 20 * u, paint);
                break;
            case LOCK:
                c.drawRoundRect(r(ox, oy, u, 5.5f, 10.5f, 18.5f, 20.5f), 2 * u, 2 * u, paint);
                c.drawArc(r(ox, oy, u, 8, 4, 16, 13), 180f, 180f, false, paint);
                dot(c, ox + 12 * u, oy + 15.5f * u, 1.7f * u);
                break;
            case SHIELD:
                Path sh = new Path();
                sh.moveTo(ox + 12 * u, oy + 3.2f * u);
                sh.lineTo(ox + 19 * u, oy + 5.8f * u);
                sh.lineTo(ox + 19 * u, oy + 11.5f * u);
                sh.cubicTo(ox + 19 * u, oy + 16.5f * u, ox + 15.8f * u, oy + 19.4f * u,
                        ox + 12 * u, oy + 20.8f * u);
                sh.cubicTo(ox + 8.2f * u, oy + 19.4f * u, ox + 5 * u, oy + 16.5f * u,
                        ox + 5 * u, oy + 11.5f * u);
                sh.lineTo(ox + 5 * u, oy + 5.8f * u);
                sh.close();
                c.drawPath(sh, paint);
                Path tick = new Path();
                tick.moveTo(ox + 9 * u, oy + 11.8f * u);
                tick.lineTo(ox + 11.3f * u, oy + 14.2f * u);
                tick.lineTo(ox + 15.2f * u, oy + 9.3f * u);
                c.drawPath(tick, paint);
                break;
            case BOLT:
                Path bolt = new Path();
                bolt.moveTo(ox + 13.2f * u, oy + 3 * u);
                bolt.lineTo(ox + 6 * u, oy + 13.2f * u);
                bolt.lineTo(ox + 11 * u, oy + 13.2f * u);
                bolt.lineTo(ox + 10.4f * u, oy + 21 * u);
                bolt.lineTo(ox + 18 * u, oy + 10.6f * u);
                bolt.lineTo(ox + 12.8f * u, oy + 10.6f * u);
                bolt.close();
                paint.setStyle(Paint.Style.FILL);
                c.drawPath(bolt, paint);
                paint.setStyle(Paint.Style.STROKE);
                break;
            case REFRESH:
                c.drawArc(r(ox, oy, u, 5, 5, 19, 19), -40f, 290f, false, paint);
                Path ah = new Path();
                ah.moveTo(ox + 19.2f * u, oy + 3.8f * u);
                ah.lineTo(ox + 19.4f * u, oy + 8.6f * u);
                ah.lineTo(ox + 14.8f * u, oy + 8.2f * u);
                c.drawPath(ah, paint);
                break;
            case GLOBE:
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.6f * u, paint);
                c.drawArc(r(ox, oy, u, 8, 3.4f, 16, 20.6f), 90f, 180f, false, paint);
                c.drawArc(r(ox, oy, u, 8, 3.4f, 16, 20.6f), -90f, 180f, false, paint);
                c.drawLine(ox + 3.6f * u, oy + 12 * u, ox + 20.4f * u, oy + 12 * u, paint);
                break;
            case LAYERS:
                for (int i = 0; i < 3; i++) {
                    float y = 6.5f + i * 4.6f;
                    Path layer = new Path();
                    layer.moveTo(ox + 12 * u, oy + y * u);
                    layer.lineTo(ox + 20.5f * u, oy + (y + 3.4f) * u);
                    layer.lineTo(ox + 12 * u, oy + (y + 6.8f) * u);
                    layer.lineTo(ox + 3.5f * u, oy + (y + 3.4f) * u);
                    layer.close();
                    if (i == 0) c.drawPath(layer, paint);
                    else {
                        Path part = new Path();
                        part.moveTo(ox + 3.5f * u, oy + (y + 3.4f) * u);
                        part.lineTo(ox + 12 * u, oy + (y + 6.8f) * u);
                        part.lineTo(ox + 20.5f * u, oy + (y + 3.4f) * u);
                        c.drawPath(part, paint);
                    }
                }
                break;
            case CHECK:
                Path ck = new Path();
                ck.moveTo(ox + 4.5f * u, oy + 12.5f * u);
                ck.lineTo(ox + 9.8f * u, oy + 17.8f * u);
                ck.lineTo(ox + 19.5f * u, oy + 6.5f * u);
                c.drawPath(ck, paint);
                break;
            case CLOCK:
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.6f * u, paint);
                c.drawLine(ox + 12 * u, oy + 12 * u, ox + 12 * u, oy + 7 * u, paint);
                c.drawLine(ox + 12 * u, oy + 12 * u, ox + 15.8f * u, oy + 14 * u, paint);
                break;
            case TUNNEL:
                c.drawArc(r(ox, oy, u, 4, 7, 20, 23), 180f, 180f, false, paint);
                c.drawArc(r(ox, oy, u, 7.5f, 10.5f, 16.5f, 19.5f), 180f, 180f, false, paint);
                c.drawLine(ox + 4 * u, oy + 20 * u, ox + 20 * u, oy + 20 * u, paint);
                break;
            case PSIPHON: { // spiral: arcs of shrinking radius, rotating start
                for (int i = 0; i < 3; i++) {
                    float r0 = 8.6f - i * 2.7f;
                    c.drawArc(r(ox, oy, u, 12 - r0, 12 - r0, 12 + r0, 12 + r0),
                            -90f + i * 70f, 270f, false, paint);
                }
                dot(c, ox + 12 * u, oy + 12 * u, 1.5f * u);
                break;
            }
            case LOG:
                for (int i = 0; i < 3; i++) {
                    float y = 7f + i * 5f;
                    dot(c, ox + 5 * u, oy + y * u, 1.3f * u);
                    c.drawLine(ox + 9 * u, oy + y * u, ox + 19.5f * u, oy + y * u, paint);
                }
                break;
            case HEX: { // brand mark: hexagon, emerald ring feel, power core
                Path hex = new Path();
                for (int i = 0; i < 6; i++) {
                    double a = Math.toRadians(60 * i - 90);
                    float x = ox + (12 + 8.8f * (float) Math.cos(a)) * u;
                    float y = oy + (12 + 8.8f * (float) Math.sin(a)) * u;
                    if (i == 0) hex.moveTo(x, y); else hex.lineTo(x, y);
                }
                hex.close();
                c.drawPath(hex, paint);
                c.drawArc(r(ox, oy, u, 8.2f, 8.6f, 15.8f, 16.2f), -55f, 290f,
                        false, paint);
                c.drawLine(ox + 12 * u, oy + 7.4f * u, ox + 12 * u,
                        oy + 12 * u, paint);
                break;
            }
            case ORBIT: { // core with an orbit ring and satellite
                c.drawCircle(ox + 12 * u, oy + 12 * u, 3.4f * u, paint);
                c.save();
                c.rotate(-24f, ox + 12 * u, oy + 12 * u);
                c.drawOval(r(ox, oy, u, 3.2f, 8.6f, 20.8f, 15.4f), paint);
                c.restore();
                dot(c, ox + 18.6f * u, oy + 7.2f * u, 1.7f * u);
                break;
            }
            case LINK: { // two interlocked links: one engine inside another
                c.save();
                c.rotate(-45f, ox + 12 * u, oy + 12 * u);
                c.drawRoundRect(r(ox, oy, u, 3.6f, 8.8f, 13.6f, 15.2f),
                        3.2f * u, 3.2f * u, paint);
                c.drawRoundRect(r(ox, oy, u, 10.4f, 8.8f, 20.4f, 15.2f),
                        3.2f * u, 3.2f * u, paint);
                c.restore();
                break;
            }
            case ROUTE: { // path with two nodes: dial out through Psiphon
                Path route = new Path();
                route.moveTo(ox + 6 * u, oy + 18 * u);
                route.cubicTo(ox + 6 * u, oy + 11 * u, ox + 18 * u,
                        oy + 13 * u, ox + 18 * u, oy + 6 * u);
                c.drawPath(route, paint);
                c.drawCircle(ox + 6 * u, oy + 18 * u, 2.6f * u, paint);
                dot(c, ox + 18 * u, oy + 6 * u, 2.2f * u);
                break;
            }

            case SLIDERS:
                for (int i = 0; i < 3; i++) {
                    float y = 7f + i * 5f;
                    float kx = i == 1 ? 8f : 15f;
                    c.drawLine(ox + 4 * u, oy + y * u, ox + 20 * u, oy + y * u, paint);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(Theme.card());
                    c.drawCircle(ox + kx * u, oy + y * u, 2.5f * u, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setColor(color);
                    c.drawCircle(ox + kx * u, oy + y * u, 2.5f * u, paint);
                }
                break;
            case BOLT_OUTLINE: { // M13 2 4 14h7l-1 8 10-12h-7z, stroked
                Path b = new Path();
                b.moveTo(ox + 13 * u, oy + 2 * u);
                b.lineTo(ox + 4 * u, oy + 14 * u);
                b.lineTo(ox + 11 * u, oy + 14 * u);
                b.lineTo(ox + 10 * u, oy + 22 * u);
                b.lineTo(ox + 20 * u, oy + 10 * u);
                b.lineTo(ox + 13 * u, oy + 10 * u);
                b.close();
                paint.setStrokeWidth(1.7f * u);
                c.drawPath(b, paint);
                break;
            }
            case SLIDERS2: { // preview: two tracks, knobs at 12 and 16
                paint.setStrokeWidth(1.7f * u);
                c.drawLine(ox + 4 * u, oy + 7 * u, ox + 10 * u, oy + 7 * u, paint);
                c.drawLine(ox + 14 * u, oy + 7 * u, ox + 20 * u, oy + 7 * u, paint);
                c.drawLine(ox + 4 * u, oy + 17 * u, ox + 14 * u, oy + 17 * u, paint);
                c.drawLine(ox + 18 * u, oy + 17 * u, ox + 20 * u, oy + 17 * u, paint);
                c.drawCircle(ox + 12 * u, oy + 7 * u, 2 * u, paint);
                c.drawCircle(ox + 16 * u, oy + 17 * u, 2 * u, paint);
                break;
            }
            case WIFI:
                c.drawArc(r(ox, oy, u, 3.5f, 5f, 20.5f, 22f), 215f, 110f, false, paint);
                c.drawArc(r(ox, oy, u, 6.5f, 8f, 17.5f, 19f), 215f, 110f, false, paint);
                c.drawArc(r(ox, oy, u, 9.3f, 10.8f, 14.7f, 16.2f), 215f, 110f, false, paint);
                dot(c, ox + 12 * u, oy + 18.6f * u, 1.7f * u);
                break;
            case ROCKET: {
                Path rk = new Path();
                rk.moveTo(ox + 17.5f * u, oy + 3.5f * u);
                rk.cubicTo(ox + 13 * u, oy + 5 * u, ox + 9 * u, oy + 9 * u,
                        ox + 8 * u, oy + 14 * u);
                rk.lineTo(ox + 5 * u, oy + 19 * u);
                rk.lineTo(ox + 10 * u, oy + 16 * u);
                rk.cubicTo(ox + 15 * u, oy + 15 * u, ox + 19 * u, oy + 11 * u,
                        ox + 20.5f * u, oy + 6.5f * u);
                rk.close();
                c.drawPath(rk, paint);
                c.drawCircle(ox + 15.2f * u, oy + 8.8f * u, 2.1f * u, paint);
                Path flame = new Path();
                flame.moveTo(ox + 6.5f * u, oy + 17.5f * u);
                flame.cubicTo(ox + 5 * u, oy + 19.5f * u, ox + 4.5f * u,
                        oy + 20.5f * u, ox + 4 * u, oy + 21 * u);
                c.drawPath(flame, paint);
                break;
            }
            case INFO:
                c.drawCircle(ox + 12 * u, oy + 12 * u, 8.6f * u, paint);
                c.drawLine(ox + 12 * u, oy + 11 * u, ox + 12 * u, oy + 16.5f * u, paint);
                dot(c, ox + 12 * u, oy + 7.8f * u, 1.5f * u);
                break;
            case SHARE:
                c.drawCircle(ox + 6 * u, oy + 12 * u, 2.8f * u, paint);
                c.drawCircle(ox + 17.5f * u, oy + 5.5f * u, 2.8f * u, paint);
                c.drawCircle(ox + 17.5f * u, oy + 18.5f * u, 2.8f * u, paint);
                c.drawLine(ox + 8.5f * u, oy + 10.6f * u, ox + 15 * u, oy + 6.9f * u, paint);
                c.drawLine(ox + 8.5f * u, oy + 13.4f * u, ox + 15 * u, oy + 17.1f * u, paint);
                break;
            case COPY:
                c.drawRoundRect(r(ox, oy, u, 8.5f, 8.5f, 20, 20), 2 * u, 2 * u, paint);
                Path cp = new Path();
                cp.moveTo(ox + 15.5f * u, oy + 8.5f * u);
                cp.lineTo(ox + 15.5f * u, oy + 6 * u);
                cp.quadTo(ox + 15.5f * u, oy + 4 * u, ox + 13.5f * u, oy + 4 * u);
                cp.lineTo(ox + 6 * u, oy + 4 * u);
                cp.quadTo(ox + 4 * u, oy + 4 * u, ox + 4 * u, oy + 6 * u);
                cp.lineTo(ox + 4 * u, oy + 13.5f * u);
                cp.quadTo(ox + 4 * u, oy + 15.5f * u, ox + 6 * u, oy + 15.5f * u);
                cp.lineTo(ox + 8.5f * u, oy + 15.5f * u);
                c.drawPath(cp, paint);
                break;
            case CLIPBOARD:
                c.drawRoundRect(r(ox, oy, u, 6, 5, 18, 20.5f), 2 * u, 2 * u, paint);
                c.drawRoundRect(r(ox, oy, u, 9, 3, 15, 7), 1.6f * u, 1.6f * u, paint);
                Path car = new Path();
                car.moveTo(ox + 14.5f * u, oy + 12 * u);
                car.lineTo(ox + 10 * u, oy + 15 * u);
                car.lineTo(ox + 14.5f * u, oy + 18 * u);
                c.drawPath(car, paint);
                break;
            case PLUS:
                c.drawLine(ox + 12 * u, oy + 5 * u, ox + 12 * u, oy + 19 * u, paint);
                c.drawLine(ox + 5 * u, oy + 12 * u, ox + 19 * u, oy + 12 * u, paint);
                break;
            case CLOSE:
                c.drawLine(ox + 6 * u, oy + 6 * u, ox + 18 * u, oy + 18 * u, paint);
                c.drawLine(ox + 18 * u, oy + 6 * u, ox + 6 * u, oy + 18 * u, paint);
                break;
            case CHEV_L: {
                Path ch = new Path();
                ch.moveTo(ox + 14.5f * u, oy + 5 * u);
                ch.lineTo(ox + 8 * u, oy + 12 * u);
                ch.lineTo(ox + 14.5f * u, oy + 19 * u);
                c.drawPath(ch, paint);
                break;
            }
            case CHEV_R: {
                Path ch = new Path();
                ch.moveTo(ox + 9.5f * u, oy + 5 * u);
                ch.lineTo(ox + 16 * u, oy + 12 * u);
                ch.lineTo(ox + 9.5f * u, oy + 19 * u);
                c.drawPath(ch, paint);
                break;
            }
            case CHEV_D: {
                Path ch = new Path();
                ch.moveTo(ox + 5 * u, oy + 9.5f * u);
                ch.lineTo(ox + 12 * u, oy + 16 * u);
                ch.lineTo(ox + 19 * u, oy + 9.5f * u);
                c.drawPath(ch, paint);
                break;
            }
            case CHEV_U: {
                Path ch = new Path();
                ch.moveTo(ox + 5 * u, oy + 14.5f * u);
                ch.lineTo(ox + 12 * u, oy + 8 * u);
                ch.lineTo(ox + 19 * u, oy + 14.5f * u);
                c.drawPath(ch, paint);
                break;
            }
            case PLAY: {
                Path pl = new Path();
                pl.moveTo(ox + 8 * u, oy + 5.5f * u);
                pl.lineTo(ox + 18.5f * u, oy + 12 * u);
                pl.lineTo(ox + 8 * u, oy + 18.5f * u);
                pl.close();
                c.drawPath(pl, paint);
                break;
            }
            case FLASH:
                c.drawRoundRect(r(ox, oy, u, 8.5f, 3.5f, 15.5f, 7.5f), 1.4f * u, 1.4f * u, paint);
                Path fb = new Path();
                fb.moveTo(ox + 9.5f * u, oy + 7.5f * u);
                fb.lineTo(ox + 10.3f * u, oy + 20.5f * u);
                fb.lineTo(ox + 13.7f * u, oy + 20.5f * u);
                fb.lineTo(ox + 14.5f * u, oy + 7.5f * u);
                c.drawPath(fb, paint);
                dot(c, ox + 12 * u, oy + 12.5f * u, 1.3f * u);
                break;
            case INFINITY: {
                Path inf = new Path();
                inf.moveTo(ox + 12 * u, oy + 12 * u);
                inf.cubicTo(ox + 9 * u, oy + 7.5f * u, ox + 3.5f * u, oy + 7.5f * u,
                        ox + 3.5f * u, oy + 12 * u);
                inf.cubicTo(ox + 3.5f * u, oy + 16.5f * u, ox + 9 * u, oy + 16.5f * u,
                        ox + 12 * u, oy + 12 * u);
                inf.cubicTo(ox + 15 * u, oy + 7.5f * u, ox + 20.5f * u, oy + 7.5f * u,
                        ox + 20.5f * u, oy + 12 * u);
                inf.cubicTo(ox + 20.5f * u, oy + 16.5f * u, ox + 15 * u, oy + 16.5f * u,
                        ox + 12 * u, oy + 12 * u);
                c.drawPath(inf, paint);
                break;
            }
            case NODES:
                c.drawCircle(ox + 6.5f * u, oy + 6.5f * u, 2.6f * u, paint);
                c.drawCircle(ox + 17.5f * u, oy + 10 * u, 2.6f * u, paint);
                c.drawCircle(ox + 9 * u, oy + 17.5f * u, 2.6f * u, paint);
                c.drawLine(ox + 8.7f * u, oy + 7.8f * u, ox + 15.2f * u, oy + 9.2f * u, paint);
                c.drawLine(ox + 7.6f * u, oy + 9 * u, ox + 8.4f * u, oy + 15 * u, paint);
                c.drawLine(ox + 15.6f * u, oy + 12 * u, ox + 11.2f * u, oy + 15.9f * u, paint);
                break;
            case QR: {
                float[][] sq = {{4, 4}, {14.5f, 4}, {4, 14.5f}};
                for (float[] s2 : sq) {
                    c.drawRoundRect(r(ox, oy, u, s2[0], s2[1], s2[0] + 5.5f,
                            s2[1] + 5.5f), 1.2f * u, 1.2f * u, paint);
                    dot(c, ox + (s2[0] + 2.75f) * u, oy + (s2[1] + 2.75f) * u, 1.3f * u);
                }
                dot(c, ox + 16.5f * u, oy + 16.5f * u, 1.4f * u);
                dot(c, ox + 20f * u, oy + 16.5f * u, 1.4f * u);
                dot(c, ox + 16.5f * u, oy + 20f * u, 1.4f * u);
                dot(c, ox + 20f * u, oy + 20f * u, 1.4f * u);
                break;
            }
            case LIST:
                for (int i = 0; i < 2; i++) {
                    float y = 8.5f + i * 7f;
                    Path gt = new Path();
                    gt.moveTo(ox + 4 * u, oy + (y - 2.6f) * u);
                    gt.lineTo(ox + 7.4f * u, oy + y * u);
                    gt.lineTo(ox + 4 * u, oy + (y + 2.6f) * u);
                    c.drawPath(gt, paint);
                    c.drawLine(ox + 10.5f * u, oy + y * u, ox + 20 * u, oy + y * u, paint);
                }
                break;
            case BRACES: {
                Path bl = new Path();
                bl.moveTo(ox + 9 * u, oy + 4 * u);
                bl.cubicTo(ox + 6.5f * u, oy + 4 * u, ox + 6.5f * u, oy + 7 * u,
                        ox + 6.5f * u, oy + 9.5f * u);
                bl.cubicTo(ox + 6.5f * u, oy + 11.2f * u, ox + 5.4f * u, oy + 11.6f * u,
                        ox + 4.2f * u, oy + 12 * u);
                bl.cubicTo(ox + 5.4f * u, oy + 12.4f * u, ox + 6.5f * u, oy + 12.8f * u,
                        ox + 6.5f * u, oy + 14.5f * u);
                bl.cubicTo(ox + 6.5f * u, oy + 17 * u, ox + 6.5f * u, oy + 20 * u,
                        ox + 9 * u, oy + 20 * u);
                c.drawPath(bl, paint);
                Path br = new Path();
                br.moveTo(ox + 15 * u, oy + 4 * u);
                br.cubicTo(ox + 17.5f * u, oy + 4 * u, ox + 17.5f * u, oy + 7 * u,
                        ox + 17.5f * u, oy + 9.5f * u);
                br.cubicTo(ox + 17.5f * u, oy + 11.2f * u, ox + 18.6f * u, oy + 11.6f * u,
                        ox + 19.8f * u, oy + 12 * u);
                br.cubicTo(ox + 18.6f * u, oy + 12.4f * u, ox + 17.5f * u, oy + 12.8f * u,
                        ox + 17.5f * u, oy + 14.5f * u);
                br.cubicTo(ox + 17.5f * u, oy + 17 * u, ox + 17.5f * u, oy + 20 * u,
                        ox + 15 * u, oy + 20 * u);
                c.drawPath(br, paint);
                break;
            }
            case HEART_SCAN: {
                // corner brackets + heart pulse
                float[][] corners = {{4, 8, 4, 4, 8, 4}, {16, 4, 20, 4, 20, 8},
                        {20, 16, 20, 20, 16, 20}, {8, 20, 4, 20, 4, 16}};
                for (float[] cn : corners) {
                    Path cp2 = new Path();
                    cp2.moveTo(ox + cn[0] * u, oy + cn[1] * u);
                    cp2.lineTo(ox + cn[2] * u, oy + cn[3] * u);
                    cp2.lineTo(ox + cn[4] * u, oy + cn[5] * u);
                    c.drawPath(cp2, paint);
                }
                Path heart = new Path();
                heart.moveTo(ox + 12 * u, oy + 16.4f * u);
                heart.cubicTo(ox + 7.8f * u, oy + 13.2f * u, ox + 8.2f * u,
                        oy + 8.6f * u, ox + 10.6f * u, oy + 8.6f * u);
                heart.cubicTo(ox + 11.5f * u, oy + 8.6f * u, ox + 12 * u,
                        oy + 9.4f * u, ox + 12 * u, oy + 10 * u);
                heart.cubicTo(ox + 12 * u, oy + 9.4f * u, ox + 12.5f * u,
                        oy + 8.6f * u, ox + 13.4f * u, oy + 8.6f * u);
                heart.cubicTo(ox + 15.8f * u, oy + 8.6f * u, ox + 16.2f * u,
                        oy + 13.2f * u, ox + 12 * u, oy + 16.4f * u);
                c.drawPath(heart, paint);
                break;
            }
            case EYE:
            case EYE_OFF: {
                Path eye = new Path();
                eye.moveTo(ox + 2.5f * u, oy + 12 * u);
                eye.cubicTo(ox + 6 * u, oy + 6.5f * u, ox + 9 * u,
                        oy + 5 * u, ox + 12 * u, oy + 5 * u);
                eye.cubicTo(ox + 15 * u, oy + 5 * u, ox + 18 * u,
                        oy + 6.5f * u, ox + 21.5f * u, oy + 12 * u);
                eye.cubicTo(ox + 18 * u, oy + 17.5f * u, ox + 15 * u,
                        oy + 19 * u, ox + 12 * u, oy + 19 * u);
                eye.cubicTo(ox + 9 * u, oy + 19 * u, ox + 6 * u,
                        oy + 17.5f * u, ox + 2.5f * u, oy + 12 * u);
                c.drawPath(eye, paint);
                c.drawCircle(ox + 12 * u, oy + 12 * u, 3.2f * u, paint);
                if (icon == EYE_OFF) {
                    c.drawLine(ox + 4 * u, oy + 20 * u,
                            ox + 20 * u, oy + 4 * u, paint);
                }
                break;
            }
            case HISTORY: {
                c.drawArc(r(ox, oy, u, 4.5f, 4.5f, 19.5f, 19.5f),
                        60f, 300f, false, paint);
                Path histArrow = new Path();
                histArrow.moveTo(ox + 4.2f * u, oy + 4.2f * u);
                histArrow.lineTo(ox + 4.4f * u, oy + 8.6f * u);
                histArrow.lineTo(ox + 8.8f * u, oy + 8.2f * u);
                c.drawPath(histArrow, paint);
                c.drawLine(ox + 12 * u, oy + 8.5f * u,
                        ox + 12 * u, oy + 12.5f * u, paint);
                c.drawLine(ox + 12 * u, oy + 12.5f * u,
                        ox + 15.5f * u, oy + 14.5f * u, paint);
                break;
            }
            default:
                c.drawCircle(ox + 12 * u, oy + 12 * u, 7 * u, paint);
        }
    }

    private RectF r(float ox, float oy, float u, float l, float t, float rr, float b) {
        return new RectF(ox + l * u, oy + t * u, ox + rr * u, oy + b * u);
    }

    private void dot(Canvas c, float x, float y, float radius) {
        Paint.Style old = paint.getStyle();
        paint.setStyle(Paint.Style.FILL);
        c.drawCircle(x, y, radius, paint);
        paint.setStyle(old);
    }
}
