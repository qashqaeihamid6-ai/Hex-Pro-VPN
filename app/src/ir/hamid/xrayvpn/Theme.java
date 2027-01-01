package ir.hamid.xrayvpn;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * v6.0 clean navy redesign (owner reference: a light VPN UI kit —
 * style/ideas only, own implementation, no copied assets).
 * Light is the new default: soft gray-blue background, white
 * cards, deep navy primary {@code #1B2A4A}. Dark and AMOLED stay
 * as navy-adapted variants for users who picked them (a stored
 * mode/accent choice is always respected; only a fresh install
 * with no stored choice lands on light + navy). Accent choices
 * stay (navy/teal/blue/rose); the old stored "violet" accent
 * migrates to "navy".
 *
 * All colors are raw ARGB int literals, never Color.parseColor:
 * JVM tests compile pure classes against android.jar stubs whose
 * methods throw, and this class must stay safe to load there.
 * Mode/accent are set once per process start (App/MainActivity
 * via {@link #init}) and flipped by the settings pickers, which
 * persist in hamid_xray prefs and recreate the activity, so every
 * view is rebuilt with the new palette.
 */
public final class Theme {

    /** Brand primary: deep navy. */
    public static final int NAVY = 0xFF1B2A4A;
    /** Soft gray-blue page background (light theme). */
    public static final int LIGHT_BG = 0xFFEEF1F7;

    /** True when the light theme is active. Light by default (v6.0). */
    public static volatile boolean light = true;
    /** True when the AMOLED (true-black) theme is active. */
    public static volatile boolean amoled = false;
    /** Active mode: "light" | "dark" | "amoled". */
    public static volatile String mode = "light";
    /** Active accent: "navy" | "teal" | "blue" | "rose". */
    public static volatile String accent = "navy";

    public static final String[] MODES = {"light", "dark", "amoled"};
    public static final String[] ACCENTS =
            {"navy", "teal", "blue", "rose"};

    private Theme() {}

    // Persisted in the canonical hamid_xray prefs. Read/written
    // here directly (not via Store) so this class compiles
    // standalone in the JVM test set, which excludes Store.java.
    private static final String PREF = "hamid_xray";
    private static final String KEY = "light_theme"; // v4.6 legacy
    private static final String KEY_MODE = "theme_mode";
    private static final String KEY_ACCENT = "accent";

    public static String normalizeMode(String m) {
        if (m != null) {
            for (String v : MODES) if (v.equals(m.trim())) return v;
        }
        return "light";
    }

    public static String normalizeAccent(String a) {
        if (a != null) {
            String v = a.trim();
            // v6.0: the old violet brand accent became navy.
            if ("violet".equals(v)) return "navy";
            for (String x : ACCENTS) if (x.equals(v)) return x;
        }
        return "navy";
    }

    private static void applyMode(String m) {
        mode = normalizeMode(m);
        light = "light".equals(mode);
        amoled = "amoled".equals(mode);
    }

    /** Read the persisted choice (canonical hamid_xray prefs).
     *  No stored choice at all -> light (v6.0 default); an
     *  explicit stored dark/AMOLED choice is kept as-is. */
    public static void init(Context ctx) {
        SharedPreferences prefs =
                ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        String m;
        if (prefs.contains(KEY_MODE)) {
            m = prefs.getString(KEY_MODE, "light");
        } else if (prefs.contains(KEY)) {
            // v4.6 migration: boolean light_theme -> theme_mode.
            m = prefs.getBoolean(KEY, true) ? "light" : "dark";
        } else {
            m = "light";
        }
        applyMode(m);
        accent = normalizeAccent(prefs.getString(KEY_ACCENT, "navy"));
    }

    /** Persist + apply a new mode; caller recreates the UI. */
    public static void setMode(Context ctx, String m) {
        applyMode(m);
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString(KEY_MODE, mode)
                .putBoolean(KEY, light).apply();
    }

    /** Persist + apply a new accent; caller recreates the UI. */
    public static void setAccent(Context ctx, String a) {
        accent = normalizeAccent(a);
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString(KEY_ACCENT, accent).apply();
    }

    /** Back-compat (v4.6 callers/tests). */
    public static void setLight(Context ctx, boolean value) {
        setMode(ctx, value ? "light" : "dark");
    }

    public static boolean isLight() {
        return light;
    }

    /** Pick the value for the active theme (AMOLED uses dark). */
    public static int pick(int dark, int lightValue) {
        return light ? lightValue : dark;
    }

    /** Pick with an explicit AMOLED value. */
    public static int pick3(int dark, int lightValue, int amoledValue) {
        if (light) return lightValue;
        return amoled ? amoledValue : dark;
    }

    // ---- accent palette ----
    // {dark/amoled text accent, light text accent, deep (fills,
    // white text on top), gradient start, gradient end, hero brand}
    private static int[] accentRow() {
        switch (accent) {
            case "teal":
                return new int[]{0xFF35E9BB, 0xFF0B7A63, 0xFF0B7A63,
                        0xFF12B981, 0xFF0B7A63, 0xFF35E9BB};
            case "blue":
                return new int[]{0xFF7CC7FF, 0xFF1763A6, 0xFF1763A6,
                        0xFF2E8FD4, 0xFF1763A6, 0xFF7CC7FF};
            case "rose":
                return new int[]{0xFFFF9DB8, 0xFFC2255C, 0xFFC2255C,
                        0xFFE83E6B, 0xFFC2255C, 0xFFFF9DB8};
            default: // navy (brand primary #1B2A4A)
                return new int[]{0xFFA8C0EA, NAVY, NAVY,
                        0xFF33507F, NAVY, 0xFFA8C0EA};
        }
    }

    /** Swatch colour for the accent picker (any mode). */
    public static int accentSwatch(String a) {
        String keep = accent;
        accent = normalizeAccent(a);
        int c = accentRow()[2];
        accent = keep;
        return c;
    }

    /** Brand "VPN" text colour on the home header (theme-aware). */
    public static int heroAccent() {
        return light ? accentRow()[1] : accentRow()[5];
    }

    /** Relative luminance 0..1 of an ARGB colour (pure math, for
     *  contrast checks in tests; no android.graphics.Color). */
    public static double luminance(int argb) {
        double r = channel((argb >> 16) & 0xFF);
        double g = channel((argb >> 8) & 0xFF);
        double b = channel(argb & 0xFF);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double channel(int v) {
        double c = v / 255.0;
        return c <= 0.03928 ? c / 12.92
                : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** WCAG contrast ratio between two ARGB colours. */
    public static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        double hi = Math.max(la, lb), lo = Math.min(la, lb);
        return (hi + 0.05) / (lo + 0.05);
    }

    // ---- core surfaces / text ----
    // Light: gray-blue page, white cards. Dark: deep navy page
    // and navy cards. AMOLED: true black with navy-tinted cards.
    public static int bg()      { return pick3(0xFF0C1424, LIGHT_BG, 0xFF000000); }
    public static int bgTop()   { return pick3(0xFF12203C, 0xFFE2E9F4, 0xFF000000); }
    public static int card()    { return pick3(0xFF16233C, 0xFFFFFFFF, 0xFF0A0F1A); }
    public static int card2()   { return pick3(0xFF1D2D4B, 0xFFE8EDF6, 0xFF101A2C); }
    public static int border()  { return pick3(0xFF2A3D61, 0xFFD9E0EE, 0xFF1E2C47); }
    public static int divider() { return pick3(0xFF223354, 0xFFE4E9F3, 0xFF16233C); }
    public static int txt()     { return pick(0xFFF2F5FB, NAVY); }
    public static int muted()   { return pick(0xFFA9B7CF, 0xFF55657F); }
    public static int faint()   { return pick(0xFF8496B5, 0xFF667791); }

    // ---- brand accents (darker in light for text contrast) ----
    /** Accent text colour. Named violet() before v6.0; kept as
     *  the call-site name, now navy by default. */
    public static int violet()     { return pick(accentRow()[0], accentRow()[1]); }
    /** Accent fill colour (white text sits on it). */
    public static int violetDeep() { return accentRow()[2]; }
    /** Primary navy, lifted on dark so it stays visible. */
    public static int primary()    { return pick(0xFF33507F, NAVY); }
    public static int teal()       { return pick(0xFF35E9BB, 0xFF0B7A63); }
    public static int blue()       { return pick(0xFF55B8FF, 0xFF1763A6); }
    public static int btnStart()   { return pick(accentRow()[3], accentRow()[2]); }
    public static int btnEnd()     { return pick(accentRow()[4], accentRow()[1]); }
    /** Soft accent wash behind selected rows / icon tiles. */
    public static int accentSoft() { return pick(0xFF1D2D4B, 0xFFE1E8F5); }

    // ---- circular power button (v6.0) ----
    // state: 0 off, 1 connecting, 2 on (UiViews.STATE_*).
    /** Thick ring colour: navy idle, blue connecting, teal on. */
    public static int powerRing(int state) {
        switch (state) {
            case 2: return pick(0xFF12B981, 0xFF0B7A63);
            case 1: return pick(0xFF55B8FF, 0xFF2E8FD4);
            default: return pick(0xFF4A6FA5, NAVY);
        }
    }
    /** Inner face of the power circle. */
    public static int powerFace()  { return pick3(0xFF16233C, 0xFFFFFFFF, 0xFF0A0F1A); }
    /** Power glyph colour (matches the ring family). */
    public static int powerGlyph(int state) {
        switch (state) {
            case 2: return pick(0xFF35E9BB, 0xFF0B7A63);
            case 1: return pick(0xFF7CC7FF, 0xFF1763A6);
            default: return pick(0xFFA8C0EA, NAVY);
        }
    }
    /** Pale track behind the connecting progress arc. */
    public static int powerTrack() { return pick(0xFF223354, 0xFFD9E0EE); }
    /** Soft halo disc behind the power circle. */
    public static int powerHalo()  { return pick(0xFF12203C, 0xFFDCE5F2); }

    // ---- selection / inputs / sheets / nav ----
    public static int selected()  { return pick(0xFF22365C, 0xFFE1E8F5); }
    public static int inputBg()   { return pick3(0xFF0C1424, 0xFFFFFFFF, 0xFF000000); }
    public static int navBg()     { return pick3(0xF216233C, 0xF2FFFFFF, 0xF2000000); }
    public static int sheetTop()  { return pick3(0xFF16233C, 0xFFFFFFFF, 0xFF0A0F1A); }
    public static int sheetBottom() { return pick3(0xFF0C1424, 0xFFEEF1F7, 0xFF000000); }
    public static int sheetHandle() { return pick(0xFF2A3D61, 0xFFC3CEE0); }
    /** Highlighted feature card (guide quick-start, diagnostics). */
    public static int featureTop()    { return pick(0xFF22365C, 0xFFDCE5F2); }
    public static int featureBottom() { return pick(0xFF16233C, 0xFFFFFFFF); }
    public static int featureTile()   { return pick(0xFF0C1424, 0xFFFFFFFF); }
    public static int numBg()         { return pick(0xFF22365C, 0xFFDCE5F2); }
    /** Engines-tab "smart choice" card gradient. */
    public static int autoTop(boolean sel) {
        return sel ? pick(0xFF22365C, 0xFFDCE5F2)
                : pick(0xFF1D2D4B, 0xFFFFFFFF);
    }
    public static int autoBottom(boolean sel) {
        return sel ? pick(0xFF16233C, 0xFFFFFFFF)
                : pick(0xFF16233C, 0xFFF4F7FC);
    }

    // ---- home cards (below the timer / power circle) ----
    public static int homeSheetTop()    { return pick3(0xFF16233C, 0xFFFFFFFF, 0xFF0A0F1A); }
    public static int homeSheetBottom() { return pick3(0xFF0C1424, 0xFFEEF1F7, 0xFF000000); }
    public static int homeSheetBorder() { return pick(0xFF2A3D61, 0xFFD9E0EE); }
    public static int homeHandle()      { return pick(0xFF2A3D61, 0xFFC3CEE0); }
    public static int homeBar()         { return pick(0xFF2A3D61, 0xFFC3CEE0); }
    public static int summaryBg()       { return pick3(0xFF16233C, 0xFFFFFFFF, 0xFF0A0F1A); }
    public static int summaryBorder()   { return pick(0xFF2A3D61, 0xFFD9E0EE); }
    public static int optionBg()        { return pick(0xFF16233C, 0xFFFFFFFF); }
    public static int optionBorder()    { return pick(0xFF2A3D61, 0xFFD9E0EE); }
    public static int optionIconBg()    { return pick(0xFF1D2D4B, 0xFFE8EDF6); }
    public static int groupBg()         { return pick3(0xFF16233C, 0xFFFFFFFF, 0xFF0A0F1A); }
    public static int groupBorder()     { return pick(0xFF2A3D61, 0xFFD9E0EE); }
    public static int rowDivider()      { return pick(0xFF223354, 0xFFE4E9F3); }

    // ---- status / danger ----
    public static int danger()       { return pick(0xFFFF9D9D, 0xFFC62845); }
    public static int dangerBody()   { return pick(0xFFFFB3C0, 0xFFA61E38); }
    public static int dangerBg()     { return pick(0xFF2A1218, 0xFFFDECEF); }
    public static int dangerBorder() { return pick(0xFF8A2B3D, 0xFFF0B7C2); }
    public static int logTxt()       { return pick(0xFFD5DEEE, 0xFF24365E); }
    public static int pillBg()       { return pick(0xCC16233C, 0xE6FFFFFF); }

    // ---- ping pills (Firefox countries) ----
    public static int pillNeutralBg() { return pick(0xFF1D2D4B, 0xFFE8EDF6); }
    public static int pillGoodBg()    { return pick(0xFF0E3A2E, 0xFFD9F5EA); }
    public static int pillGoodFg()    { return pick(0xFF35E9BB, 0xFF0B7A63); }
    public static int pillWarnBg()    { return pick(0xFF3D2E10, 0xFFFFF1D6); }
    public static int pillWarnFg()    { return pick(0xFFFFC24D, 0xFF8A5A00); }
    public static int pillBadBg()     { return pick(0xFF3D1620, 0xFFFDE3E8); }
    public static int pillBadFg()     { return pick(0xFFFF647C, 0xFFC62845); }

    // ---- gauge / radio / history chart (UiViews, MainActivity) ----
    public static int gaugeTrack() { return pick(0xFF223354, 0xFFD9E0EE); }
    public static int gaugeTick()  { return pick(0xFF8496B5, 0xFF7C8AA5); }
    public static int gaugeLabel() { return pick(0xFFA9B7CF, 0xFF55657F); }
    public static int gaugeMinor() { return pick(0xFF2A3D61, 0xFFC3CEE0); }
    /** Thick navy speed-gauge arc (v6.0 reference style). */
    public static int gaugeArc()   { return pick(0xFF4A6FA5, NAVY); }
    public static int gaugeArcEnd() { return pick(0xFF55B8FF, 0xFF2E8FD4); }
    public static int radioRing()  { return pick(0xFF4A5A78, 0xFF9AA9C2); }
    /** History bar chart: navy bars, pale gray-blue alternates. */
    public static int chartBar()    { return pick(0xFF4A6FA5, NAVY); }
    public static int chartBarAlt() { return pick(0xFF2A3D61, 0xFFB9C6DC); }

    // ---- home header text (v6.0: navy on light, pale on dark) ----
    public static int heroTxt()    { return pick(0xFFF2F5FB, NAVY); }
    public static int heroMuted()  { return pick(0xFFA9B7CF, 0xFF55657F); }
    public static int heroViolet() { return pick(0xFFA8C0EA, NAVY); }
    public static int heroTeal()   { return pick(0xFF35E9BB, 0xFF0B7A63); }
    public static int heroBlue()   { return pick(0xFF55B8FF, 0xFF1763A6); }
}
