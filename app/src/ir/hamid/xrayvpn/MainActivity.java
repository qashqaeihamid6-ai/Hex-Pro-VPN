package ir.hamid.xrayvpn;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.VpnService;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import libv2ray.Libv2ray;

/**
 * Hex Pro VPN 2.7 — complete UI redesign to the owner's violet-glass
 * reference design: deep violet/indigo theme, mountain hero with a
 * glossy hexagonal power button (violet disconnected, blue connecting,
 * teal connected), glass cards, floating nav, engines + advanced
 * sub-page, speed gauge, guide accordion, profiles, diagnostics.
 * Persian RTL. All engines/flows unchanged from 2.6; presentation only.
 */
public class MainActivity extends Activity {

    private static final int REQ_VPN = 10;
    private static final int REQ_QR = 11;
    private static final int REQ_FIREFOX = 12;
    private static final int REQ_NOTIFICATIONS = 13;
    static final String COPYRIGHT = "© Hamid Qashqaei";

    // v2.7 violet-glass design system
    private static final int BG = Color.parseColor("#080A14");
    private static final int CARD = Color.parseColor("#141625");
    private static final int CARD2 = Color.parseColor("#1B1E33");
    private static final int BORDER = Color.parseColor("#2A2E4A");
    private static final int VIOLET = Color.parseColor("#B99AFF");
    private static final int VIOLET_DEEP = Color.parseColor("#9061FF");
    private static final int TEAL = Color.parseColor("#35E9BB");
    private static final int BLUE = Color.parseColor("#55B8FF");
    private static final int TXT = Color.parseColor("#F5F5FA");
    private static final int MUTED = Color.parseColor("#989DB5");
    private static final int FAINT = Color.parseColor("#6E7390");

    private FrameLayout content;
    private LinearLayout navBar;
    private int tab = 0;
    private boolean advancedOpen = false;
    private boolean regionOpen = false;
    private int guideOpen = 1;
    private boolean aboutOpen = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private List<Profile> profiles = new ArrayList<>();

    // home widgets refreshed by the ticker
    private UiViews.PreviewBgView homeBg;
    private UiViews.PreviewPowerView powerView;
    private ScrollView homeScroll;
    // v4.1 home engine editor draft (preview.html flow): the editor
    // is open until the choice is confirmed once, then the summary
    // card shows; tapping it reopens the editor with the saved value.
    private Boolean editorOpen;
    private boolean draftManual;
    private String draftEngine;
    private String expandedGroup;
    private boolean animateChoices;
    private boolean animateSub;
    private UiViews.FlagView flagView;
    private UiViews.SignalView signalView;
    private TextView brandVpnTv, statusPillTv, statusTv, subtitleTv,
            summaryCurrentTv,
            countryTv, ipTv, pingTv, engineTv, bannerSubTv;
    private IconView pillIcon, bannerIcon;
    private LinearLayout pillBox, bannerBox, stageCard, errorCard,
            firstRunCard;
    private TextView stageTitleTv, stageSecTv, errorMetaTv, errorLogTv;
    private StageBar stageBar;
    private TextView downValTv, downUnitTv, upValTv, upUnitTv,
            downTotalTv, upTotalTv;
    private SparkView downSpark, upSpark;
    private long lastRx, lastTx, lastTick;
    private final List<Float> downHist = new ArrayList<>();
    private final List<Float> upHist = new ArrayList<>();
    private int lastHomeState = -1;

    private String pendingEngine;
    // v3.3: ticker bound to onStart/onStop (issue 15); the VPN
    // service itself is independent of this UI timer.
    private boolean started = false;
    private boolean pingRunning = false;
    // Profile rows keyed by link so a ping result updates only its
    // own row in place (scroll preserved, issue 13).
    private final Map<String, List<TextView>> profilePingViews = new HashMap<>();
    private ScrollView profilesScroll;
    // Firefox panel kept by reference so it can be rebuilt in place
    // on return from sign-in (issue 7).
    private LinearLayout enginesPage;
    private View firefoxPanelView;
    private boolean pendingRescan, pendingNewKey;
    // One-shot scan-mode override for "retry with full scan": used
    // for that single connection only, never written to prefs, so
    // the user's saved scan mode is unchanged afterwards.
    private String pendingScanOverride;
    // v4.0: Simple (default) / Pro mode, engine sheet state, tech panel.
    private boolean techOpen = false;
    private String openFamily = null;
    private boolean manualOpen = false;
    private Dialog engineDialog;
    private LinearLayout trafficCard, homeSpeedRow;
    private boolean proMode() { return prefs().getBoolean("pro_mode", false); }
    // Home speed row, kept so a finished test updates its label.
    private TextView homeSpeedLabelTv;

    private SharedPreferences prefs() {
        return getSharedPreferences("hamid_vpn_pro", MODE_PRIVATE);
    }

    // v2.9: Persian (default, RTL) or English (LTR). I18n.EN is set in
    // App.onCreate from the "lang" preference before any view exists.
    static int dir() {
        return I18n.EN ? View.LAYOUT_DIRECTION_LTR : View.LAYOUT_DIRECTION_RTL;
    }

    static int textDir() {
        return I18n.EN ? View.TEXT_DIRECTION_LTR : View.TEXT_DIRECTION_RTL;
    }

    /** Forward chevron: points to the end side in the current direction. */
    static int chevFwd() {
        return I18n.EN ? IconView.CHEV_R : IconView.CHEV_L;
    }

    /** Back chevron: points to the start side in the current direction. */
    static int chevBack() {
        return I18n.EN ? IconView.CHEV_L : IconView.CHEV_R;
    }

    private String engine() {
        return prefs().getString("engine", "auto");
    }

    private String scanMode() {
        return prefs().getString("scan", "balanced");
    }

    private int homeState() {
        // v3.3 (issue 1): a running tunnel whose exit is not yet
        // verified shows the blue checking state, never green.
        if (VpnEngineService.running) {
            return VpnEngineService.exitVerified
                    ? UiViews.STATE_ON : UiViews.STATE_CONNECTING;
        }
        if (VpnEngineService.connecting) return UiViews.STATE_CONNECTING;
        return UiViews.STATE_OFF;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Language: Persian RTL by default; English LTR when selected
        // in advanced settings (v2.9). Force the locale so START
        // resolves correctly on any phone locale (v2.3 bug).
        I18n.EN = "en".equals(prefs().getString("lang", "fa"));
        Locale loc = new Locale(I18n.EN ? "en" : "fa");
        Locale.setDefault(loc);
        android.content.res.Configuration cfg =
                new android.content.res.Configuration(getResources().getConfiguration());
        cfg.setLocale(loc);
        cfg.setLayoutDirection(loc);
        getResources().updateConfiguration(cfg, getResources().getDisplayMetrics());
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        profiles = Store.load(this);
        selectedProfile(); // one-time index->link migration (issue 10)

        FrameLayout root = new FrameLayout(this);
        root.setLayoutDirection(dir());
        root.setBackgroundColor(BG);
        root.addView(new BgView(this), match());
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setLayoutDirection(dir());
        content = new FrameLayout(this);
        content.setLayoutDirection(dir());
        column.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        navBar = buildNav();
        LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        navLp.setMargins(dp(14), dp(4), dp(14), dp(14));
        column.addView(navBar, navLp);
        root.addView(column, match());
        setContentView(root);
        showTab(0);
        requestNotificationPermissionIfNeeded();
        // Ticker starts in onStart (issue 15).
    }

    /**
     * Android 13+ (API 33) needs a runtime grant for the VPN
     * foreground-service notification; without it the notification
     * is silently hidden. Older versions grant it at install.
     * Declared as POST_NOTIFICATIONS in the manifest.
     */
    private void requestNotificationPermissionIfNeeded() {
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQ_NOTIFICATIONS);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        // Single timer: drop any queued copy before posting, so
        // returning to the app never stacks tickers (issue 15).
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    @Override
    protected void onStop() {
        started = false;
        handler.removeCallbacks(ticker);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Back from Mozilla sign-in (or anywhere): rebuild the
        // Firefox panel so sign-in/country/error are fresh (issue 7).
        refreshFirefoxPanel();
    }

    @Override
    protected void onDestroy() {
        started = false;
        handler.removeCallbacks(ticker);
        super.onDestroy();
    }

    private FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // ---------- generic widgets ----------

    private TextView tv(String text, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(I18n.t(text));
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(bold ? Typeface.create("sans-serif-medium", Typeface.BOLD)
                : Typeface.create("sans-serif", Typeface.NORMAL));
        t.setLayoutDirection(dir());
        t.setTextDirection(textDir());
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        return t;
    }

    private GradientDrawable glassBg(int color, float radius, int border) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{lighten(color, 10), color});
        g.setCornerRadius(dp(radius));
        g.setStroke(Math.max(1, dp(1)), border);
        return g;
    }

    private static int lighten(int color, int amt) {
        return Color.rgb(Math.min(255, Color.red(color) + amt),
                Math.min(255, Color.green(color) + amt),
                Math.min(255, Color.blue(color) + amt));
    }

    private GradientDrawable gradientBtnBg() {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#C4A8FF"), VIOLET_DEEP});
        g.setCornerRadius(dp(22));
        return g;
    }

    private FrameLayout iconTile(int icon, int iconColor, int tileColor) {
        FrameLayout tile = new FrameLayout(this);
        GradientDrawable g = new GradientDrawable();
        g.setColor(tileColor);
        g.setCornerRadius(dp(14));
        tile.setBackground(g);
        IconView iv = new IconView(this, icon, iconColor);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(24), dp(24));
        lp.gravity = Gravity.CENTER;
        tile.addView(iv, lp);
        return tile;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setLayoutDirection(dir());
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setLayoutDirection(dir());
        c.setBackground(glassBg(CARD, 20, BORDER));
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(20), dp(6), dp(20), dp(6));
        c.setLayoutParams(lp);
        return c;
    }

    /** v3.2 tidy options: quiet section heading above a group card. */
    private TextView sectionLabel(String text) {
        TextView t = tv(text, 13, MUTED, true);
        t.setPadding(dp(22), dp(16), dp(22), dp(2));
        return t;
    }

    private View divider() {
        View d = new View(this);
        d.setBackgroundColor(Color.parseColor("#2A2050"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        lp.setMargins(0, dp(12), 0, dp(12));
        d.setLayoutParams(lp);
        return d;
    }

    /** Big violet gradient primary button with optional icon. */
    private LinearLayout primaryButton(String text, int icon) {
        LinearLayout b = row();
        b.setGravity(Gravity.CENTER);
        b.setBackground(gradientBtnBg());
        b.setPadding(dp(16), dp(16), dp(16), dp(16));
        b.setElevation(dp(6));
        TextView label = tv(text, 16, Color.WHITE, true);
        label.setGravity(Gravity.CENTER);
        b.addView(label);
        if (icon >= 0) {
            IconView iv = new IconView(this, icon, Color.WHITE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(22), dp(22));
            lp.setMargins(0, 0, dp(10), 0);
            b.addView(iv, lp);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(16), dp(8), dp(16), dp(8));
        b.setLayoutParams(lp);
        return b;
    }

    private LinearLayout outlineButton(String text, int icon) {
        LinearLayout b = row();
        b.setGravity(Gravity.CENTER);
        b.setBackground(glassBg(CARD, 22, BORDER));
        b.setPadding(dp(16), dp(15), dp(16), dp(15));
        TextView label = tv(text, 15, TXT, true);
        label.setGravity(Gravity.CENTER);
        b.addView(label);
        if (icon >= 0) {
            IconView iv = new IconView(this, icon, MUTED);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(21), dp(21));
            lp.setMargins(0, 0, dp(10), 0);
            b.addView(iv, lp);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(16), dp(6), dp(16), dp(6));
        b.setLayoutParams(lp);
        return b;
    }

    private ScrollView scroll(LinearLayout inner) {
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setLayoutDirection(dir());
        inner.setPadding(0, 0, 0, dp(16));
        s.addView(inner);
        return s;
    }

    private void toast(String s) {
        Toast.makeText(this, I18n.t(s), Toast.LENGTH_LONG).show();
    }

    private TextView copyright() {
        TextView t = tv(COPYRIGHT, 10, FAINT, false);
        t.setGravity(Gravity.CENTER);
        t.setTextDirection(View.TEXT_DIRECTION_LTR);
        t.setPadding(0, dp(10), 0, dp(2));
        return t;
    }

    static final String TELEGRAM_URL = "https://t.me/hexprovpn";
    static final String GITHUB_URL =
            "https://github.com/qashqaeihamid6-ai/Hex-Pro-VPN";

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    android.net.Uri.parse(url)));
        } catch (Exception e) {
            toast(url);
        }
    }

    /** Telegram channel + GitHub links (v2.9), centered pill row. */
    private LinearLayout linksRow() {
        LinearLayout row = row();
        row.setGravity(Gravity.CENTER);
        row.setPadding(dp(16), dp(8), dp(16), dp(2));
        row.addView(linkPill(I18n.EN ? "Telegram channel" : "کانال تلگرام",
                TELEGRAM_URL));
        View sp = new View(this);
        row.addView(sp, new LinearLayout.LayoutParams(dp(10), 1));
        row.addView(linkPill("GitHub", GITHUB_URL));
        return row;
    }

    private LinearLayout linkPill(String text, final String url) {
        LinearLayout pill = row();
        pill.setGravity(Gravity.CENTER);
        pill.setBackground(glassBg(CARD, 999, BORDER));
        pill.setPadding(dp(14), dp(8), dp(14), dp(8));
        IconView iv = new IconView(this, IconView.GLOBE, VIOLET);
        pill.addView(iv, new LinearLayout.LayoutParams(dp(15), dp(15)));
        TextView label = tv(text, 12, VIOLET, true);
        label.setPadding(dp(6), 0, dp(6), 0);
        pill.addView(label);
        pill.setOnClickListener(v -> openUrl(url));
        return pill;
    }

    /** Page header: big title + subtitle at start, art/action at end. */
    private LinearLayout pageHeader(String title, String subtitle, View endView) {
        LinearLayout head = row();
        head.setPadding(dp(20), dp(20), dp(20), dp(12));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutDirection(dir());
        texts.addView(tv(title, 27, TXT, true));
        if (subtitle != null) {
            TextView sub = tv(subtitle, 13, MUTED, false);
            sub.setPadding(0, dp(3), 0, 0);
            texts.addView(sub);
        }
        head.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (endView != null) head.addView(endView);
        return head;
    }

    private FrameLayout circleBtn(int icon, int color) {
        FrameLayout b = new FrameLayout(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(CARD2);
        g.setStroke(Math.max(1, dp(1)), BORDER);
        b.setBackground(g);
        IconView iv = new IconView(this, icon, color);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(22), dp(22));
        lp.gravity = Gravity.CENTER;
        b.addView(iv, lp);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(46), dp(46)));
        return b;
    }

    // ---------- navigation ----------

    private LinearLayout buildNav() {
        // v4.1: five tabs; Firefox config has its own clearly
        // visible tab (sign-in, country, quota, error, connect).
        String[] labels = {"خانه", "پروفایل‌ها", "فایرفاکس", "ابزارها",
                "تنظیمات"};
        int[] icons = {IconView.SHIELD, IconView.PROFILE, IconView.GLOBE,
                IconView.GAUGE, IconView.SLIDERS};
        final int[] targets = {0, 4, 7, 6, 1};
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setLayoutDirection(dir());
        nav.setBackground(glassBg(Color.parseColor("#E6141625"), 28, BORDER));
        nav.setPadding(dp(6), dp(6), dp(6), dp(6));
        nav.setElevation(dp(12));
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setLayoutDirection(dir());
            item.setGravity(Gravity.CENTER);
            View glowLine = new View(this);
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(30), dp(3));
            glp.gravity = Gravity.CENTER_HORIZONTAL;
            glp.setMargins(0, 0, 0, dp(3));
            item.addView(glowLine, glp);
            IconView icon = new IconView(this, icons[i], FAINT);
            LinearLayout.LayoutParams iconLp =
                    new LinearLayout.LayoutParams(dp(23), dp(23));
            iconLp.gravity = Gravity.CENTER_HORIZONTAL;
            item.addView(icon, iconLp);
            // v2.9 centering fix: label spans the full item width with
            // centered text/alignment and no side padding, so it sits
            // exactly under the icon in both RTL and LTR (wrap-content
            // + start-aligned RTL text rendered slightly right-shifted).
            TextView label = tv(labels[i], 10, FAINT, false);
            label.setGravity(Gravity.CENTER);
            label.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            label.setIncludeFontPadding(false);
            label.setPadding(0, dp(2), 0, dp(2));
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            labelLp.gravity = Gravity.CENTER_HORIZONTAL;
            item.addView(label, labelLp);
            item.setPadding(0, dp(4), 0, dp(4));
            item.setTag(new Object[]{icon, label, icons[i], glowLine, targets[i]});
            item.setOnClickListener(v -> {
                advancedOpen = targets[idx] == 1;
                showTab(targets[idx]);
            });
            nav.addView(item, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        return nav;
    }

    private void applyNav() {
        int accent = tab == 0 ? UiViews.accentFor(homeState()) : VIOLET;
        for (int i = 0; i < navBar.getChildCount(); i++) {
            Object[] pair = (Object[]) navBar.getChildAt(i).getTag();
            int tgt = (Integer) pair[4];
            boolean sel = tgt == tab || (tgt == 6 && (tab == 2 || tab == 3 || tab == 5))
                    || (tgt == 1 && tab == 1);
            int color = sel ? accent : FAINT;
            ((IconView) pair[0]).setIcon((Integer) pair[2], color);
            TextView label = (TextView) pair[1];
            label.setTextColor(color);
            label.setTypeface(sel
                    ? Typeface.create("sans-serif-medium", Typeface.BOLD)
                    : Typeface.create("sans-serif", Typeface.NORMAL));
            View glowLine = (View) pair[3];
            if (sel) {
                GradientDrawable gd = new GradientDrawable();
                gd.setColor(accent);
                gd.setCornerRadius(dp(2));
                glowLine.setBackground(gd);
                glowLine.setVisibility(View.VISIBLE);
            } else {
                glowLine.setVisibility(View.INVISIBLE);
            }
            if (sel) {
                GradientDrawable selBg = new GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{Color.argb(70, Color.red(accent),
                                Color.green(accent), Color.blue(accent)),
                                Color.argb(18, Color.red(accent),
                                        Color.green(accent), Color.blue(accent))});
                selBg.setCornerRadius(dp(20));
                navBar.getChildAt(i).setBackground(selBg);
            } else {
                navBar.getChildAt(i).setBackground(null);
            }
        }
    }

    private void showTab(int idx) {
        tab = idx;
        applyNav();
        content.removeAllViews();
        switch (idx) {
            case 1: content.addView(advancedOpen ? advancedTab() : enginesTab()); break;
            case 2: content.addView(speedTab()); break;
            case 3: content.addView(guideTab()); break;
            case 4: content.addView(profilesTab()); break;
            case 5: content.addView(logTab()); break;
            case 6: content.addView(toolsTab()); break;
            case 7: content.addView(firefoxTab()); break;
            default: content.addView(homeTab()); break;
        }
        // v4.0 page transition: fade + gentle slide (250ms).
        View page = content.getChildAt(0);
        if (page != null) {
            page.setAlpha(0f);
            page.setTranslationY(dp(14));
            page.animate().alpha(1f).translationY(0f).setDuration(250).start();
        }
        lastHomeState = -1;
        refreshHome();
    }

    // ---------- home (v4.1: exact preview.html) ----------

    /** Display name exactly as in preview.html for an engine key. */
    private String engineDisplay(String key) {
        if (key == null) return "";
        switch (key) {
            case "auto": return I18n.t("انتخاب هوشمند");
            case "psiphon": return "Psiphon";
            case "psiphon-warp": return "Psiphon over WARP";
            case "warp-psiphon": return "WARP over Psiphon";
            case "masque": return "MASQUE";
            case "warp": return "WireGuard";
            case "firefox": return "Firefox";
            case "aether": return "Aether";
            case "xray": return "Xray";
            default: return key;
        }
    }

    private String groupOf(String key) {
        if ("psiphon".equals(key) || "psiphon-warp".equals(key)
                || "warp-psiphon".equals(key)) return "psiphon";
        if ("masque".equals(key) || "warp".equals(key)) return "warp";
        return null;
    }

    private boolean homeEditorOpen() {
        if (editorOpen == null) {
            editorOpen = !prefs().getBoolean("home_engine_saved", false);
            resetDraftFromSaved();
        }
        return editorOpen;
    }

    private void resetDraftFromSaved() {
        draftManual = !"auto".equals(engine());
        draftEngine = draftManual ? engine() : "";
        expandedGroup = draftManual ? groupOf(draftEngine) : null;
    }

    /** Save the editor draft as the real engine preference. */
    private boolean saveEngineDraft() {
        if (draftManual && (draftEngine == null || draftEngine.isEmpty()))
            return false;
        prefs().edit()
                .putString("engine", draftManual ? draftEngine : "auto")
                .putBoolean("home_engine_saved", true).apply();
        editorOpen = false;
        return true;
    }

    private String heroIdleSubtitle() {
        return "auto".equals(engine())
                ? I18n.t("انتخاب هوشمند مسیر اتصال")
                : I18n.t("موتور انتخاب‌شده · ") + engineDisplay(engine());
    }

    /** Rebuild home in place (editor interactions), keeping scroll. */
    private void rebuildHome() {
        final int y = homeScroll != null ? homeScroll.getScrollY() : 0;
        content.removeAllViews();
        content.addView(homeTab());
        if (homeScroll != null) {
            homeScroll.post(() -> homeScroll.scrollTo(0, y));
        }
        lastHomeState = -1;
        refreshHome();
    }

    private GradientDrawable roundedBg(int color, float radius, int border) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        if (border != 0) g.setStroke(Math.max(1, dp(1)), border);
        return g;
    }

    private GradientDrawable gradientBg(
            GradientDrawable.Orientation orient, int[] colors,
            float radius, int border) {
        GradientDrawable g = new GradientDrawable(orient, colors);
        g.setCornerRadius(dp(radius));
        if (border != 0) g.setStroke(Math.max(1, dp(1)), border);
        return g;
    }

    private void clipRounded(View v, float radius) {
        final float r = dp(radius);
        v.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline o) {
                o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
    }

    private TextView previewTv(String text, float size, int color,
                               boolean bold) {
        TextView t = tv(text, size, color, bold);
        t.setIncludeFontPadding(false);
        return t;
    }

    private LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    private View homeTab() {
        final boolean editing = homeEditorOpen();
        FrameLayout root = new FrameLayout(this);
        root.setLayoutDirection(dir());
        homeBg = new UiViews.PreviewBgView(this);
        root.addView(homeBg, match());

        homeScroll = new ScrollView(this);
        homeScroll.setFillViewport(true);
        final LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setLayoutDirection(dir());
        homeScroll.addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, orr, ob) ->
                        column.setMinimumHeight(b - t));
        // MATCH_PARENT + fillViewport: column is at least viewport
        // tall (spacer pushes the sheet to the bottom) and grows /
        // scrolls when the expanded editor is taller.
        homeScroll.addView(column, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(homeScroll, match());

        // .top: brand only (preview demo pill dropped in the real app)
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(24), dp(25), dp(24), dp(25));
        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.HORIZONTAL);
        brand.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        brand.addView(new UiViews.BrandLogoView(this), lp(dp(26), dp(29)));
        LinearLayout brandText = new LinearLayout(this);
        brandText.setOrientation(LinearLayout.HORIZONTAL);
        brandText.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        LinearLayout.LayoutParams btLp = lp(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        btLp.setMarginStart(dp(8));
        TextView brandMain = previewTv("Hex Pro ", 19,
                Color.parseColor("#F5F4FF"), true);
        brandMain.setTextDirection(View.TEXT_DIRECTION_LTR);
        brandMain.setLetterSpacing(-0.02f);
        brandText.addView(brandMain);
        brandVpnTv = previewTv("VPN", 19, Color.parseColor("#B79AFF"), false);
        brandVpnTv.setTextDirection(View.TEXT_DIRECTION_LTR);
        brandText.addView(brandVpnTv);
        brand.addView(brandText, btLp);
        top.addView(brand);
        column.addView(top);

        // .hero: mountains behind, glass hex power, title, subtitle
        FrameLayout hero = new FrameLayout(this);
        hero.setLayoutDirection(dir());
        UiViews.MountainsView mountains = new UiViews.MountainsView(this);
        FrameLayout.LayoutParams mLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(170));
        mLp.gravity = Gravity.BOTTOM;
        mLp.bottomMargin = dp(15);
        hero.addView(mountains, mLp);
        LinearLayout heroCol = new LinearLayout(this);
        heroCol.setOrientation(LinearLayout.VERTICAL);
        heroCol.setLayoutDirection(dir());
        heroCol.setGravity(Gravity.CENTER_HORIZONTAL);
        heroCol.setPadding(dp(15), dp(13), dp(15), dp(32));
        powerView = new UiViews.PreviewPowerView(this);
        LinearLayout.LayoutParams pLp = lp(dp(148), dp(158));
        pLp.gravity = Gravity.CENTER_HORIZONTAL;
        powerView.setLayoutParams(pLp);
        powerView.setContentDescription(I18n.t("آماده برای اتصال"));
        powerView.setOnClickListener(v -> {
            v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(110)
                    .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f)
                            .setDuration(180).start()).start();
            onPower();
        });
        heroCol.addView(powerView);
        statusTv = previewTv("آماده برای اتصال", 19,
                Color.parseColor("#F5F4FF"), true);
        statusTv.setGravity(Gravity.CENTER);
        statusTv.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        LinearLayout.LayoutParams stLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(17);
        heroCol.addView(statusTv, stLp);
        subtitleTv = previewTv(heroIdleSubtitle(), 12,
                Color.parseColor("#AAA5C4"), false);
        subtitleTv.setGravity(Gravity.CENTER);
        subtitleTv.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        subtitleTv.setMaxLines(2);
        subtitleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams suLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        suLp.topMargin = dp(8);
        heroCol.addView(subtitleTv, suLp);
        hero.addView(heroCol, match());
        column.addView(hero, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // sheet anchored to the bottom (preview margin-top:auto)
        View spacer = new View(this);
        column.addView(spacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setLayoutDirection(dir());
        sheet.setPadding(dp(20), dp(12), dp(20), dp(editing ? 24 : 30));
        if (editing) {
            GradientDrawable sheetBg = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{Color.parseColor("#1B1B2D"),
                            Color.parseColor("#10111E")});
            sheetBg.setCornerRadii(new float[]{dp(29), dp(29), dp(29),
                    dp(29), 0, 0, 0, 0});
            sheetBg.setStroke(Math.max(1, dp(1)),
                    Color.parseColor("#20FFFFFF"));
            sheet.setBackground(sheetBg);
            sheet.setElevation(dp(10));
            View handle = new View(this);
            handle.setBackground(roundedBg(
                    Color.parseColor("#48485C"), 8, 0));
            LinearLayout.LayoutParams hLp = lp(dp(40), dp(4));
            hLp.gravity = Gravity.CENTER_HORIZONTAL;
            hLp.bottomMargin = dp(21);
            sheet.addView(handle, hLp);
            sheet.addView(engineEditor());
        } else {
            sheet.addView(engineSummary());
        }
        sheet.addView(homeNotices());
        View homebar = new View(this);
        homebar.setBackground(roundedBg(Color.parseColor("#50FFFFFF"), 6, 0));
        LinearLayout.LayoutParams hbLp = lp(dp(100), dp(4));
        hbLp.gravity = Gravity.CENTER_HORIZONTAL;
        hbLp.topMargin = dp(editing ? 21 : 30);
        sheet.addView(homebar, hbLp);
        column.addView(sheet, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return root;
    }

    /** Connecting stage + error actions; hidden in the idle preview. */
    private View homeNotices() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(dir());

        stageCard = new LinearLayout(this);
        stageCard.setOrientation(LinearLayout.VERTICAL);
        stageCard.setLayoutDirection(dir());
        stageCard.setPadding(dp(4), dp(14), dp(4), 0);
        LinearLayout stageRow = row();
        stageTitleTv = previewTv("", 12, Color.parseColor("#AAA5C4"), false);
        stageRow.addView(stageTitleTv, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        stageSecTv = previewTv("", 11, Color.parseColor("#9290AE"), false);
        stageRow.addView(stageSecTv);
        TextView cancel = previewTv("لغو", 12,
                Color.parseColor("#B89AFF"), true);
        cancel.setPadding(dp(14), dp(4), dp(2), dp(4));
        cancel.setOnClickListener(v -> onPower());
        stageRow.addView(cancel);
        stageCard.addView(stageRow);
        stageBar = new StageBar(this);
        LinearLayout.LayoutParams sbLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(5));
        sbLp.topMargin = dp(10);
        stageCard.addView(stageBar, sbLp);
        stageCard.setVisibility(View.GONE);
        box.addView(stageCard);

        errorCard = new LinearLayout(this);
        errorCard.setOrientation(LinearLayout.VERTICAL);
        errorCard.setLayoutDirection(dir());
        errorCard.setPadding(dp(4), dp(14), dp(4), 0);
        errorMetaTv = previewTv("", 11, Color.parseColor("#FF9D9D"), false);
        errorMetaTv.setLineSpacing(dp(3), 1f);
        errorCard.addView(errorMetaTv);
        LinearLayout retry = outlineButton("تلاش مجدد با اسکن کامل", -1);
        ((LinearLayout.LayoutParams) retry.getLayoutParams())
                .setMargins(0, dp(10), 0, 0);
        retry.setOnClickListener(v ->
                startConnect(engine(), true, false, "thorough"));
        errorCard.addView(retry);
        LinearLayout logShort = outlineButton(
                "مشاهده‌ی لاگ و تشخیص خودکار", -1);
        ((LinearLayout.LayoutParams) logShort.getLayoutParams())
                .setMargins(0, dp(8), 0, 0);
        logShort.setOnClickListener(v -> showTab(5));
        errorCard.addView(logShort);
        errorCard.setVisibility(View.GONE);
        box.addView(errorCard);

        // v4.3 (LML idea, ideas only): clear three-step guidance
        // for a first-time user, gone for good after the first
        // verified connection so home stays decluttered.
        firstRunCard = new LinearLayout(this);
        firstRunCard.setOrientation(LinearLayout.VERTICAL);
        firstRunCard.setLayoutDirection(dir());
        firstRunCard.setPadding(dp(4), dp(14), dp(4), 0);
        TextView steps = previewTv(
                "سه قدم تا اتصال: ۱) انتخاب هوشمند را نگه دار "
                + "۲) دکمه‌ی شش‌ضلعی را بزن ۳) تمام؛ بهترین مسیر "
                + "خودش انتخاب می‌شود.",
                12, Color.parseColor("#A5A2BD"), false);
        steps.setLineSpacing(dp(4), 1f);
        firstRunCard.addView(steps);
        firstRunCard.setVisibility(
                prefs().getBoolean("has_connected_once", false)
                        ? View.GONE : View.VISIBLE);
        box.addView(firstRunCard);
        return box;
    }

    private View engineSummary() {
        LinearLayout summary = row();
        summary.setBackground(roundedBg(Color.parseColor("#191A2B"), 18,
                Color.parseColor("#14FFFFFF")));
        summary.setPadding(dp(20), dp(17), dp(20), dp(17));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutDirection(dir());
        texts.addView(previewTv("موتور اتصال", 11,
                Color.parseColor("#A5A2BD"), false));
        summaryCurrentTv = previewTv(engineDisplay(engine()), 15,
                Color.parseColor("#F5F4FF"), true);
        TextView current = summaryCurrentTv;
        LinearLayout.LayoutParams cLp = lp(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.topMargin = dp(7);
        texts.addView(current, cLp);
        summary.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView change = previewTv(I18n.t("تغییر موتور")
                + (I18n.EN ? " ›" : " ‹"), 13,
                Color.parseColor("#B89AFF"), false);
        summary.addView(change);
        summary.setOnClickListener(v -> {
            resetDraftFromSaved();
            editorOpen = true;
            rebuildHome();
        });
        return summary;
    }

    private View engineEditor() {
        LinearLayout editor = new LinearLayout(this);
        editor.setOrientation(LinearLayout.VERTICAL);
        editor.setLayoutDirection(dir());

        LinearLayout heading = row();
        LinearLayout.LayoutParams headLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        headLp.bottomMargin = dp(19);
        heading.setLayoutParams(headLp);
        TextView h1 = previewTv("موتور اتصال", 19,
                Color.parseColor("#F5F4FF"), true);
        h1.setLetterSpacing(-0.02f);
        heading.addView(h1, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        heading.addView(previewTv("انتخاب روش اتصال", 11,
                Color.parseColor("#A89FC2"), false));
        editor.addView(heading);

        editor.addView(engineOption(false));
        editor.addView(engineOption(true));

        if (draftManual) {
            LinearLayout choices = new LinearLayout(this);
            choices.setOrientation(LinearLayout.VERTICAL);
            choices.setLayoutDirection(dir());
            LinearLayout.LayoutParams chLp = lp(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            chLp.topMargin = dp(15);
            chLp.bottomMargin = dp(10);
            choices.setLayoutParams(chLp);
            TextView label = previewTv("موتورهای اتصال", 11,
                    Color.parseColor("#9290AE"), false);
            LinearLayout.LayoutParams lLp = lp(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lLp.setMarginStart(dp(4));
            lLp.setMarginEnd(dp(4));
            lLp.bottomMargin = dp(10);
            choices.addView(label, lLp);
            choices.addView(engineGroup());
            editor.addView(choices);
            if (animateChoices) {
                animateChoices = false;
                choices.setAlpha(0f);
                choices.setTranslationY(-dp(7));
                choices.animate().alpha(1f).translationY(0f)
                        .setDuration(240).start();
            }
        }

        boolean applyEnabled = !draftManual
                || (draftEngine != null && !draftEngine.isEmpty());
        LinearLayout apply = row();
        apply.setGravity(Gravity.CENTER);
        apply.setBackground(gradientBg(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#A17AFF"),
                        Color.parseColor("#7746E3")}, 16, 0));
        apply.setElevation(dp(6));
        apply.setAlpha(applyEnabled ? 1f : 0.45f);
        String applyText = draftManual && applyEnabled
                ? I18n.t("تأیید ") + engineDisplay(draftEngine)
                : I18n.t("تأیید انتخاب");
        TextView applyLabel = previewTv(applyText, 14,
                Color.parseColor("#F5F4FF"), true);
        applyLabel.setGravity(Gravity.CENTER);
        apply.addView(applyLabel);
        LinearLayout.LayoutParams aLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(51));
        aLp.topMargin = dp(10);
        apply.setLayoutParams(aLp);
        if (applyEnabled) {
            apply.setOnClickListener(v -> {
                String chosen = draftManual ? draftEngine : "auto";
                if (saveEngineDraft()) {
                    rebuildHome();
                    if ("firefox".equals(chosen))
                        toast("تنظیمات فایرفاکس در تب فایرفاکس است");
                }
            });
        }
        editor.addView(apply);
        return editor;
    }

    /** Smart / manual option card, exactly as preview .option. */
    private View engineOption(final boolean manual) {
        boolean selected = draftManual == manual;
        LinearLayout opt = row();
        opt.setPadding(dp(13), dp(15), dp(13), dp(15));
        if (selected) {
            opt.setBackground(gradientBg(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{Color.parseColor("#1C7E4BDE"),
                            Color.parseColor("#239157FF")}, 18,
                    Color.parseColor("#809061FF")));
        } else {
            opt.setBackground(roundedBg(Color.parseColor("#03FFFFFF"), 18,
                    Color.parseColor("#10FFFFFF")));
        }
        LinearLayout.LayoutParams oLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        oLp.bottomMargin = dp(10);
        opt.setLayoutParams(oLp);

        FrameLayout ico = new FrameLayout(this);
        ico.setBackground(roundedBg(selected
                ? Color.parseColor("#279362FF")
                : Color.parseColor("#08FFFFFF"), 14, 0));
        IconView icon = new IconView(this,
                manual ? IconView.SLIDERS2 : IconView.BOLT_OUTLINE,
                Color.parseColor(selected ? "#C3A6FF" : "#AAA6C1"));
        FrameLayout.LayoutParams iLp = new FrameLayout.LayoutParams(
                dp(22), dp(22));
        iLp.gravity = Gravity.CENTER;
        ico.addView(icon, iLp);
        LinearLayout.LayoutParams icoLp = lp(dp(41), dp(41));
        icoLp.setMarginEnd(dp(13));
        opt.addView(ico, icoLp);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setLayoutDirection(dir());
        LinearLayout titleRow = row();
        titleRow.addView(previewTv(manual ? "انتخاب دستی" : "انتخاب هوشمند",
                14, Color.parseColor("#F5F4FF"), true));
        if (!manual) {
            TextView badge = previewTv("پیشنهادی", 9,
                    Color.parseColor("#C1A6FF"), false);
            badge.setBackground(roundedBg(
                    Color.parseColor("#1CA170FF"), 6, 0));
            badge.setPadding(dp(7), dp(4), dp(7), dp(4));
            LinearLayout.LayoutParams bLp = lp(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            bLp.setMarginStart(dp(7));
            titleRow.addView(badge, bLp);
        }
        info.addView(titleRow);
        String desc = manual
                ? (draftEngine == null || draftEngine.isEmpty()
                        ? I18n.t("موتور دلخواهت را انتخاب کن")
                        : engineDisplay(draftEngine))
                : I18n.t("انتخاب خودکار بر اساس وضعیت شبکه");
        TextView descTv = previewTv(desc, 11,
                Color.parseColor("#A4A2BB"), false);
        if (manual && draftEngine != null && !draftEngine.isEmpty())
            descTv.setTextDirection(View.TEXT_DIRECTION_LTR);
        descTv.setLineSpacing(dp(8), 1f);
        LinearLayout.LayoutParams dLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = dp(5);
        info.addView(descTv, dLp);
        opt.addView(info, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        UiViews.RadioView radio = new UiViews.RadioView(this, selected);
        LinearLayout.LayoutParams rLp = lp(dp(19), dp(19));
        rLp.setMarginStart(dp(13));
        opt.addView(radio, rLp);

        opt.setOnClickListener(v -> {
            if (draftManual != manual) {
                draftManual = manual;
                animateChoices = manual;
                rebuildHome();
            }
        });
        return opt;
    }

    /** Manual engine group: Psiphon(3) / WARP(2) / Firefox / Aether / Xray. */
    private View engineGroup() {
        String[][] groups = {
                {"Psiphon", "P", "psiphon", "psiphon-warp", "warp-psiphon"},
                {"WARP", "W", "masque", "warp"},
                {"Firefox", "F", "firefox"},
                {"Aether", "A", "aether"},
                {"Xray", "X", "xray"}};
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setLayoutDirection(dir());
        group.setBackground(roundedBg(Color.parseColor("#800D0E19"), 18,
                Color.parseColor("#0DFFFFFF")));
        clipRounded(group, 18);

        // Flatten visible rows first so dividers land exactly.
        java.util.List<View> rows = new ArrayList<>();
        for (String[] g : groups) {
            boolean hasItems = g.length > 3;
            boolean active = false;
            for (int i = 2; i < g.length; i++)
                if (g[i].equals(draftEngine)) active = true;
            boolean open = hasItems && g[0].toLowerCase(Locale.US)
                    .equals(expandedGroup);
            rows.add(engineGroupRow(g, hasItems, active, open));
            if (open) {
                LinearLayout sub = new LinearLayout(this);
                sub.setOrientation(LinearLayout.VERTICAL);
                sub.setLayoutDirection(dir());
                sub.setBackgroundColor(Color.parseColor("#098B5CF6"));
                sub.setPaddingRelative(dp(24), 0, 0, 0);
                for (int i = 2; i < g.length; i++)
                    sub.addView(engineSubRow(g[i]));
                rows.add(sub);
                if (animateSub) {
                    animateSub = false;
                    sub.setAlpha(0f);
                    sub.setTranslationY(-dp(7));
                    sub.animate().alpha(1f).translationY(0f)
                            .setDuration(200).start();
                }
            }
        }
        for (int i = 0; i < rows.size(); i++) {
            group.addView(rows.get(i));
            if (i < rows.size() - 1) {
                View d = new View(this);
                d.setBackgroundColor(Color.parseColor("#0BFFFFFF"));
                group.addView(d, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                        Math.max(1, dp(1))));
            }
        }
        return group;
    }

    private View engineGroupRow(final String[] g, boolean hasItems,
                                boolean active, boolean open) {
        LinearLayout r = row();
        r.setMinimumHeight(dp(53));
        r.setPadding(dp(15), dp(13), dp(15), dp(13));
        if (active)
            r.setBackgroundColor(Color.parseColor("#109365FF"));
        TextView symbol = previewTv(g[1], 14,
                Color.parseColor("#BDA4FF"), true);
        symbol.setGravity(Gravity.CENTER);
        symbol.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        symbol.setTextDirection(View.TEXT_DIRECTION_LTR);
        symbol.setBackground(roundedBg(Color.parseColor("#13A58AFF"), 10, 0));
        LinearLayout.LayoutParams sLp = lp(dp(29), dp(29));
        sLp.setMarginEnd(dp(12));
        r.addView(symbol, sLp);
        TextView name = previewTv(g[0], 14, Color.parseColor(
                active ? "#BD9DFF" : "#F5F4FF"), false);
        name.setTextDirection(View.TEXT_DIRECTION_LTR);
        name.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        r.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (hasItems) {
            TextView count = previewTv(g.length - 2 == 3
                    ? "۳ روش" : "۲ روش", 10,
                    Color.parseColor("#8889A3"), false);
            LinearLayout.LayoutParams cLp = lp(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.setMarginEnd(dp(8));
            r.addView(count, cLp);
            TextView arrow = previewTv(I18n.EN ? "›" : "‹", 19,
                    Color.parseColor("#9693AD"), false);
            arrow.setTextDirection(View.TEXT_DIRECTION_LTR);
            if (open) arrow.setRotation(I18n.EN ? 90f : -90f);
            r.addView(arrow);
        } else if (active) {
            r.addView(previewTv("✓", 16, Color.parseColor("#B896FF"), false));
        }
        r.setOnClickListener(v -> {
            if (hasItems) {
                String key = g[0].toLowerCase(Locale.US);
                expandedGroup = key.equals(expandedGroup) ? null : key;
                animateSub = expandedGroup != null;
            } else {
                draftEngine = g[2];
                expandedGroup = null;
            }
            rebuildHome();
        });
        return r;
    }

    private View engineSubRow(final String key) {
        boolean chosen = key.equals(draftEngine);
        LinearLayout r = row();
        r.setMinimumHeight(dp(45));
        r.setPadding(dp(15), dp(10), dp(15), dp(10));
        if (chosen)
            r.setBackgroundColor(Color.parseColor("#109365FF"));
        TextView name = previewTv(engineDisplay(key), 12, Color.parseColor(
                chosen ? "#BD9DFF" : "#F5F4FF"), false);
        name.setTextDirection(View.TEXT_DIRECTION_LTR);
        name.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        r.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (chosen)
            r.addView(previewTv("✓", 16, Color.parseColor("#B896FF"), false));
        r.setOnClickListener(v -> {
            draftEngine = key;
            rebuildHome();
        });
        return r;
    }

    private LinearLayout trafficCell(boolean download) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setLayoutDirection(dir());
        int color = download ? TEAL : VIOLET;
        LinearLayout labelRow = row();
        IconView arrow = new IconView(this,
                download ? IconView.DOWNLOAD : IconView.UPLOAD, color);
        labelRow.addView(arrow, new LinearLayout.LayoutParams(dp(17), dp(17)));
        TextView label = tv(download ? "دانلود" : "آپلود", 13, color, true);
        label.setPadding(0, 0, dp(6), 0);
        labelRow.addView(label);
        cell.addView(labelRow);
        LinearLayout valueRow = row();
        valueRow.setGravity(Gravity.BOTTOM);
        TextView val = tv("0", 27, TXT, true);
        val.setTextDirection(View.TEXT_DIRECTION_LTR);
        valueRow.addView(val);
        TextView unit = tv("KB/s", 12, MUTED, false);
        unit.setTextDirection(View.TEXT_DIRECTION_LTR);
        unit.setPadding(dp(5), 0, 0, dp(5));
        valueRow.addView(unit);
        valueRow.setPadding(0, dp(4), 0, 0);
        cell.addView(valueRow);
        SparkView spark = new SparkView(this, color);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(34));
        spLp.setMargins(0, dp(8), 0, dp(6));
        cell.addView(spark, spLp);
        LinearLayout totalRow = row();
        totalRow.addView(tv("حجم کل", 12, MUTED, false));
        View sp = new View(this);
        totalRow.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));
        TextView total = tv("0 KB", 12, MUTED, false);
        total.setTextDirection(View.TEXT_DIRECTION_LTR);
        totalRow.addView(total);
        cell.addView(totalRow);
        if (download) {
            downValTv = val; downUnitTv = unit; downSpark = spark; downTotalTv = total;
        } else {
            upValTv = val; upUnitTv = unit; upSpark = spark; upTotalTv = total;
        }
        return cell;
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!started) return;
            refreshHome();
            handler.removeCallbacks(this);
            handler.postDelayed(this, 500);
        }
    };

    /** Protocol/engine actually in use right now, for home display.
     *  Prefer the service label (e.g. "WARP · MASQUE", "Xray · VLESS");
     *  fall back to the engine key's display name. Empty when idle. */
    private String activeProtocolLabel() {
        if (!VpnEngineService.running && !VpnEngineService.connecting)
            return "";
        String label = VpnEngineService.engineLabel;
        if (label != null && !label.isEmpty() && !"—".equals(label))
            return I18n.t(label);
        String key = VpnEngineService.engineKey;
        if (key == null || key.isEmpty() || "auto".equals(key)) return "";
        return engineDisplay(key);
    }

    private void refreshHome() {
        if (tab == 5) { refreshLog(); return; }
        if (tab != 0 || statusTv == null) return;
        boolean running = VpnEngineService.running;
        boolean connecting = VpnEngineService.connecting;
        int state = homeState();
        if (state != lastHomeState) {
            if (state == UiViews.STATE_ON && lastHomeState >= 0
                    && powerView != null) {
                powerView.performHapticFeedback(
                        android.view.HapticFeedbackConstants.CONFIRM);
                powerView.animate().scaleX(1.05f).scaleY(1.05f)
                        .setDuration(160)
                        .withEndAction(() -> powerView.animate().scaleX(1f)
                                .scaleY(1f).setDuration(200).start()).start();
            }
            lastHomeState = state;
            applyNav();
        }
        if (homeBg != null) homeBg.setState(state);
        float prog = VpnEngineService.scanStageTotal > 0
                ? (float) VpnEngineService.scanStageIndex
                / VpnEngineService.scanStageTotal : -1f;
        if (powerView != null) powerView.setState(state, prog);

        // v3.3 (issue 1): green/protected only after exit verification.
        boolean exitVerified = VpnEngineService.exitVerified;
        boolean exitChecking = VpnEngineService.exitChecking;
        long elapsed = running && VpnEngineService.connectedSince > 0
                ? (System.currentTimeMillis()
                        - VpnEngineService.connectedSince) / 1000 : 0;
        int subColor = Color.parseColor("#AAA5C4");
        // v4.2: always name the protocol/engine that actually
        // connected (auto mode used to hide it). Live: engineKey/
        // engineLabel update on every fallback stage, and this
        // refresh runs every 500ms.
        String proto = activeProtocolLabel();
        if (summaryCurrentTv != null) {
            summaryCurrentTv.setText((running || connecting) && !proto.isEmpty()
                    ? ("auto".equals(engine())
                            ? I18n.t("انتخاب هوشمند") + " · " + proto
                            : proto)
                    : engineDisplay(engine()));
        }
        if (running && exitVerified) {
            statusTv.setText(I18n.t("اتصال امن برقرار است"));
            long ping = VpnEngineService.pingMs;
            subtitleTv.setText((proto.isEmpty() ? "" : proto + " · ")
                    + faClock(elapsed) + " · "
                    + NetUtil.countryFa(VpnEngineService.exitLoc)
                    + (ping >= 0 ? " · " + faNum(ping) + " ms" : "")
                    + (VpnEngineService.exitIp.isEmpty() ? ""
                            : " · " + VpnEngineService.exitIp));
            subColor = TEAL;
        } else if (running) {
            statusTv.setText(I18n.t(exitChecking
                    ? "تونل برقرار است؛ بررسی خروجی…"
                    : "تونل برقرار است؛ خروجی تأیید نشده"));
            subtitleTv.setText((proto.isEmpty() ? "" : proto + " · ")
                    + faClock(elapsed) + " · " + I18n.t(exitChecking
                    ? "در حال بررسی خروجی…" : "خروجی هنوز تأیید نشده است"));
            subColor = BLUE;
        } else if (connecting) {
            statusTv.setText(I18n.t("در حال اتصال…"));
            String stage = VpnEngineService.scanStageLabel;
            subtitleTv.setText((proto.isEmpty() ? ""
                    : I18n.t("تلاش با ") + proto + " · ")
                    + (stage == null || stage.isEmpty()
                    ? I18n.t(VpnEngineService.statusText) : I18n.t(stage)));
        } else if (!VpnEngineService.lastError.isEmpty()) {
            statusTv.setText(I18n.t("اتصال برقرار نشد"));
            subtitleTv.setText(I18n.t(VpnEngineService.lastError));
        } else {
            statusTv.setText(I18n.t("آماده برای اتصال"));
            subtitleTv.setText(heroIdleSubtitle());
        }
        subtitleTv.setTextColor(subColor);
        subtitleTv.setTextSize(12);
        statusTv.setTextSize(19);

        if (stageCard != null) {
            stageCard.setVisibility(connecting ? View.VISIBLE : View.GONE);
            if (connecting) {
                String stage = VpnEngineService.scanStageLabel;
                stageTitleTv.setText((stage == null || stage.isEmpty()
                        ? I18n.t(VpnEngineService.statusText)
                        : I18n.t(stage))
                        + (VpnEngineService.scanStageTotal > 0
                        ? I18n.t(" · مرحلهٔ ")
                                + faNum(VpnEngineService.scanStageIndex)
                                + I18n.t(" از ")
                                + faNum(VpnEngineService.scanStageTotal)
                        : ""));
                long sec = VpnEngineService.scanStartedAt > 0
                        ? (System.currentTimeMillis()
                                - VpnEngineService.scanStartedAt) / 1000 : 0;
                stageSecTv.setText(faNum(sec) + I18n.t(" ثانیه"));
                stageBar.setFrac(prog >= 0 ? prog : 0.15f);
            }
        }
        if (running && exitVerified
                && !prefs().getBoolean("has_connected_once", false)) {
            prefs().edit().putBoolean("has_connected_once", true).apply();
        }
        if (firstRunCard != null) {
            firstRunCard.setVisibility(
                    !running && !connecting
                            && !prefs().getBoolean(
                                    "has_connected_once", false)
                            ? View.VISIBLE : View.GONE);
        }
        if (errorCard != null) {
            boolean showError = !running && !connecting
                    && !VpnEngineService.lastError.isEmpty();
            errorCard.setVisibility(showError ? View.VISIBLE : View.GONE);
            if (showError) {
                errorMetaTv.setText(VpnEngineService.lastError
                        + (VpnEngineService.lastLogLine.isEmpty() ? ""
                                : "\n" + VpnEngineService.lastLogLine));
            }
        }
    }

    private void setRate(TextView val, TextView unit, double bytesPerSec) {
        if (bytesPerSec < 1024) {
            val.setText(faNum(Math.round(bytesPerSec)));
            unit.setText("B/s");
        } else if (bytesPerSec < 1024 * 1024) {
            val.setText(faNum(Math.round(bytesPerSec / 102.4) / 10.0));
            unit.setText("KB/s");
        } else {
            val.setText(faNum(Math.round(bytesPerSec / 104857.6) / 10.0));
            unit.setText("MB/s");
        }
    }

    private void pushHist(List<Float> hist, float v) {
        hist.add(v);
        while (hist.size() > 40) hist.remove(0);
    }

    // ---- stable profile selection by link (issue 10) ----

    /**
     * Selected profile, keyed by link via Store.selectedLink.
     * Migrates the old index selection once; a stale/empty link
     * falls back to the first profile and persists that choice.
     */
    private Profile selectedProfile() {
        if (profiles.isEmpty()) return null;
        String link = Store.selectedLink(this);
        if (link != null && !link.isEmpty()) {
            for (Profile p : profiles) {
                if (link.equals(p.link)) {
                    if (!prefs().getBoolean("selected_link_migrated", false)) {
                        prefs().edit()
                                .putBoolean("selected_link_migrated", true).apply();
                    }
                    return p;
                }
            }
        }
        if (!prefs().getBoolean("selected_link_migrated", false)) {
            prefs().edit().putBoolean("selected_link_migrated", true).apply();
            int old = Store.selected(this);
            if (old >= 0 && old < profiles.size()) {
                Store.setSelectedLink(this, profiles.get(old).link);
                return profiles.get(old);
            }
        }
        Store.setSelectedLink(this, profiles.get(0).link);
        return profiles.get(0);
    }

    private boolean profileExists(String link) {
        if (link == null) return false;
        for (Profile p : profiles) if (link.equals(p.link)) return true;
        return false;
    }

    private String selectedLabel() {
        Profile sel = selectedProfile();
        return sel != null ? sel.name : "کانفیگی انتخاب نشده";
    }

    private String engineLabelOf(String key) {
        switch (key) {
            case "auto": return "خودکار";
            case "masque": return "WARP · MASQUE";
            case "warp": return "WARP · WireGuard";
            case "aether": return "Aether · gool";
            case "psiphon": return "سایفون";
            case "psiphon-warp": return "سایفون روی وارپ";
            case "warp-psiphon": return "وارپ روی سایفون";
            case "xray": return "Xray";
            case "firefox": return "فایرفاکس";
            default: return key;
        }
    }

    // ---------- engines tab ----------

    private static final String[][] ENGINES = {
            {"auto", "انتخاب خودکار",
                    "بهترین مسیر در دسترس را پیدا می‌کند."},
            {"psiphon", "سایفون",
                    "فقط تونل سایفون؛ به کلید و ثبت وارپ و اسکن endpoint نیاز ندارد. اگر وارپ روی شبکه‌ات پیدا نمی‌شود، اول این را امتحان کن."},
            {"psiphon-warp", "سایفون روی وارپ (PoW)",
                    "مثل موتور PoW پروژه‌ی UAC: اول وارپ با MASQUE روی HTTP/2 بالا می‌آید و سایفون از داخل آن رد می‌شود؛ خروجی سایفون است."},
            {"warp-psiphon", "وارپ روی سایفون",
                    "ثبت کلید و اسکن endpoint وارپ از مسیر خروجی سایفون انجام می‌شود؛ برای شبکه‌هایی که ثبت/اسکن مستقیم وارپ رویشان فیلتر است."},
            {"masque", "WARP · MASQUE",
                    "کلید و ثبت دستگاه خودکار، اسکن endpoint، اتصال MASQUE روی HTTP/3 و در صورت نیاز HTTP/2. بدون واردکردن کانفیگ."},
            {"warp", "WARP · WireGuard",
                    "کلید و ثبت دستگاه خودکار، اسکن endpointهای WireGuard و ساخت خودکار کانفیگ. بدون واردکردن کانفیگ."},
            {"aether", "Aether · gool",
                    "هسته‌ی Aether: تونل WireGuard داخل MASQUE با NAT64؛ خروجی کشور دیگری می‌گیرد. اسکن و ثبت خودکار."},
            {"firefox", "فایرفاکس",
                    "VPN رایگان داخلی فایرفاکس با حساب موزیلای خودت؛ ماهانه ۵۰ گیگ، حدود ۳۳ کشور. غیررسمی است و وابسته به موزیلا نیست."},
            {"xray", "Xray",
                    "کانفیگ خودت: VLESS / VMess / Trojan / Shadowsocks یا لینک اشتراک، از تب پروفایل."},
    };
    private static final int[] ENGINE_ICONS = {IconView.BOLT, IconView.PSIPHON,
            IconView.INFINITY, IconView.ROUTE, IconView.LAYERS, IconView.KEY,
            IconView.TUNNEL, IconView.GLOBE, IconView.NODES};

    // ---------- v4.0 tools tab ----------
    private View toolsTab() {
        LinearLayout page = new LinearLayout(this);
        page.addView(pageHeader("ابزارها", "تست سرعت، عیب‌یابی و راهنما", null));
        String[][] items = {
                {"تست سرعت", "کیفیت اتصال در مسیر فعلی"},
                {"لاگ و عیب‌یابی", "گزارش تشخیص و لاگ اتصال"},
                {"راهنما", "آموزش و پرسش‌های پرتکرار"}};
        int[] icons = {IconView.GAUGE, IconView.LOG, IconView.GUIDE};
        int[] targets = {2, 5, 3};
        LinearLayout group = card();
        group.setPadding(dp(14), dp(4), dp(14), dp(4));
        for (int i = 0; i < items.length; i++) {
            final int tgt = targets[i];
            LinearLayout cell = row();
            cell.setPadding(dp(8), dp(13), dp(8), dp(13));
            cell.addView(iconTile(icons[i], VIOLET, CARD2),
                    new LinearLayout.LayoutParams(dp(46), dp(46)));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setLayoutDirection(dir());
            texts.setPadding(0, 0, dp(14), 0);
            texts.addView(tv(items[i][0], 15, TXT, true));
            texts.addView(tv(items[i][1], 12, MUTED, false));
            cell.addView(texts, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            cell.addView(new IconView(this, chevFwd(), FAINT),
                    new LinearLayout.LayoutParams(dp(18), dp(18)));
            cell.setOnClickListener(v -> showTab(tgt));
            group.addView(cell);
            if (i < items.length - 1) group.addView(divider());
        }
        page.addView(group);
        page.addView(linksRow());
        page.addView(copyright());
        return scroll(page);
    }

    private View enginesTab() {
        LinearLayout page = new LinearLayout(this);
        UiViews.ArtView chip = new UiViews.ArtView(this, 0);
        chip.setLayoutParams(new LinearLayout.LayoutParams(dp(84), dp(84)));
        page.addView(pageHeader("موتور اتصال", "مسیر اتصال را انتخاب کن.", chip));

        // Big highlighted auto card.
        boolean autoSel = "auto".equals(engine());
        LinearLayout auto = row();
        GradientDrawable autoBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor(autoSel ? "#3D2A75" : "#241A47"),
                        Color.parseColor(autoSel ? "#241A47" : "#141625")});
        autoBg.setCornerRadius(dp(26));
        autoBg.setStroke(Math.max(1, dp(1)),
                autoSel ? VIOLET_DEEP : BORDER);
        auto.setBackground(autoBg);
        auto.setPadding(dp(18), dp(18), dp(18), dp(18));
        LinearLayout.LayoutParams autoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        autoLp.setMargins(dp(16), dp(6), dp(16), dp(6));
        auto.setLayoutParams(autoLp);
        auto.addView(iconTile(IconView.BOLT, VIOLET, CARD2),
                new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout autoTexts = new LinearLayout(this);
        autoTexts.setOrientation(LinearLayout.VERTICAL);
        autoTexts.setLayoutDirection(dir());
        autoTexts.setPadding(0, 0, dp(14), 0);
        autoTexts.addView(tv("انتخاب خودکار", 17, TXT, true));
        TextView autoSub = tv("بهترین مسیر در دسترس را پیدا می‌کند.", 12, MUTED, false);
        autoSub.setPadding(0, dp(3), 0, 0);
        autoTexts.addView(autoSub);
        auto.addView(autoTexts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        auto.addView(new UiViews.RadioView(this, autoSel),
                new LinearLayout.LayoutParams(dp(30), dp(30)));
        auto.setOnClickListener(v -> {
            prefs().edit().putString("engine", "auto").apply();
            showTab(1);
        });
        page.addView(auto);

        // Manual engines grouped by family (v3.2 tidy options).
        String[][] groups = {
                {"خانواده‌ی سایفون", "psiphon", "psiphon-warp", "warp-psiphon"},
                {"خانواده‌ی وارپ", "masque", "warp", "aether"},
                {"موتورهای دیگر", "firefox", "xray"},
        };
        for (String[] grp : groups) {
            page.addView(sectionLabel(grp[0]));
            LinearLayout group = card();
            group.setPadding(dp(14), dp(4), dp(14), dp(4));
            for (int gi = 1; gi < grp.length; gi++) {
                int ei = -1;
                for (int k = 1; k < ENGINES.length; k++) {
                    if (ENGINES[k][0].equals(grp[gi])) ei = k;
                }
                if (ei < 0) continue;
                String[] e = ENGINES[ei];
                boolean selected = e[0].equals(engine());
                LinearLayout cell = row();
                cell.setPadding(dp(8), dp(11), dp(8), dp(11));
                if (selected) {
                    GradientDrawable sel = new GradientDrawable();
                    sel.setColor(Color.parseColor("#2A1E52"));
                    sel.setCornerRadius(dp(18));
                    cell.setBackground(sel);
                }
                cell.addView(iconTile(ENGINE_ICONS[ei],
                                selected ? VIOLET : MUTED, CARD2),
                        new LinearLayout.LayoutParams(dp(44), dp(44)));
                TextView name = tv(e[1], 15,
                        selected ? TXT : Color.parseColor("#D9D2F2"), true);
                name.setPadding(0, 0, dp(14), 0);
                cell.addView(name, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                cell.addView(new UiViews.RadioView(this, selected),
                        new LinearLayout.LayoutParams(dp(28), dp(28)));
                cell.setOnClickListener(v -> {
                    prefs().edit().putString("engine", e[0]).apply();
                    showTab(1);
                });
                group.addView(cell);
                if (gi < grp.length - 1) {
                    View d = new View(this);
                    d.setBackgroundColor(Color.parseColor("#2A2050"));
                    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
                    dlp.setMargins(dp(60), 0, dp(8), 0);
                    group.addView(d, dlp);
                }
            }
            page.addView(group);
        }

        // Selected engine description, quiet.
        for (String[] e : ENGINES) {
            if (e[0].equals(engine()) && !"auto".equals(e[0])) {
                TextView desc = tv(e[2], 12, MUTED, false);
                desc.setLineSpacing(dp(4), 1f);
                desc.setPadding(dp(22), dp(4), dp(22), dp(2));
                page.addView(desc);
            }
        }

        enginesPage = page;
        firefoxPanelView = null;
        if ("firefox".equals(engine())) {
            firefoxPanelView = firefoxPanel();
            page.addView(firefoxPanelView);
        }

        // Advanced settings row.
        LinearLayout adv = row();
        adv.setBackground(glassBg(CARD, 26, BORDER));
        adv.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams advLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        advLp.setMargins(dp(16), dp(10), dp(16), dp(6));
        adv.setLayoutParams(advLp);
        adv.addView(iconTile(IconView.SLIDERS, VIOLET, CARD2),
                new LinearLayout.LayoutParams(dp(50), dp(50)));
        LinearLayout advTexts = new LinearLayout(this);
        advTexts.setOrientation(LinearLayout.VERTICAL);
        advTexts.setLayoutDirection(dir());
        advTexts.setPadding(0, 0, dp(14), 0);
        advTexts.addView(tv("تنظیمات پیشرفته", 16, TXT, true));
        TextView advSub = tv("حالت اسکن، کشور خروجی و کلید وارپ", 12, MUTED, false);
        advSub.setPadding(0, dp(3), 0, 0);
        advTexts.addView(advSub);
        adv.addView(advTexts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        adv.addView(new IconView(this, chevFwd(), FAINT),
                new LinearLayout.LayoutParams(dp(18), dp(18)));
        adv.setOnClickListener(v -> {
            advancedOpen = true;
            showTab(1);
        });
        page.addView(adv);
        return scroll(page);
    }


    // ---------- v4.1 dedicated Firefox tab ----------

    private View firefoxTab() {
        LinearLayout page = new LinearLayout(this);
        page.addView(pageHeader("فایرفاکس", "تنظیمات اتصال فایرفاکس",
                circleBtn(IconView.GLOBE, VIOLET)));
        boolean signedIn = FirefoxAuth.isSessionToken(
                Store.firefoxSession(this));
        boolean busy = VpnEngineService.running
                || VpnEngineService.connecting;
        LinearLayout connectCard = card();
        LinearLayout head = row();
        TextView symbol = previewTv("F", 16,
                Color.parseColor("#BDA4FF"), true);
        symbol.setGravity(Gravity.CENTER);
        symbol.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        symbol.setTextDirection(View.TEXT_DIRECTION_LTR);
        symbol.setBackground(roundedBg(
                Color.parseColor("#13A58AFF"), 12, 0));
        LinearLayout.LayoutParams symLp = lp(dp(42), dp(42));
        symLp.setMarginEnd(dp(12));
        head.addView(symbol, symLp);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutDirection(dir());
        texts.addView(tv("Firefox", 16, TXT, true));
        texts.addView(tv("firefox".equals(engine())
                ? "موتور فعلی" : "تنظیمات اتصال فایرفاکس", 12, MUTED, false));
        head.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        connectCard.addView(head);
        LinearLayout connect = primaryButton(
                busy ? "قطع اتصال" : "اتصال با فایرفاکس", -1);
        ((LinearLayout.LayoutParams) connect.getLayoutParams())
                .setMargins(0, dp(14), 0, 0);
        connect.setOnClickListener(v -> {
            if (VpnEngineService.running || VpnEngineService.connecting) {
                onPower();
            } else if (!FirefoxAuth.isSessionToken(
                    Store.firefoxSession(this))) {
                toast("اول وارد حساب موزیلا شو");
            } else {
                prefs().edit().putString("engine", "firefox")
                        .putBoolean("home_engine_saved", true).apply();
                editorOpen = false;
                startConnect("firefox", false, false);
            }
        });
        connectCard.addView(connect);
        if (!"firefox".equals(engine())) {
            LinearLayout choose = outlineButton(
                    "انتخاب فایرفاکس به‌عنوان موتور", -1);
            ((LinearLayout.LayoutParams) choose.getLayoutParams())
                    .setMargins(0, dp(8), 0, 0);
            choose.setOnClickListener(v -> {
                prefs().edit().putString("engine", "firefox")
                        .putBoolean("home_engine_saved", true).apply();
                editorOpen = false;
                toast("فایرفاکس به‌عنوان موتور انتخاب شد");
                showTab(7);
            });
            connectCard.addView(choose);
        }
        page.addView(connectCard);
        // Sign-in/out, quota, last error, country picker (all here).
        enginesPage = page;
        firefoxPanelView = firefoxPanel();
        page.addView(firefoxPanelView);
        page.addView(linksRow());
        page.addView(copyright());
        return scroll(page);
    }

    /** Rebuild the Firefox panel in place (issue 7), keeping scroll. */
    private void refreshFirefoxPanel() {
        if (enginesPage == null || firefoxPanelView == null) return;
        if (tab != 7 && (advancedOpen || !"firefox".equals(engine())))
            return;
        int idx = enginesPage.indexOfChild(firefoxPanelView);
        if (idx < 0) return;
        View fresh = firefoxPanel();
        enginesPage.removeViewAt(idx);
        enginesPage.addView(fresh, idx);
        firefoxPanelView = fresh;
    }

    private View firefoxPanel() {
        LinearLayout box = card();
        box.setPadding(dp(18), dp(14), dp(18), dp(14));
        boolean signedIn = FirefoxAuth.isSessionToken(Store.firefoxSession(this));
        String email = Store.firefoxEmail(this);
        if (email == null) email = "";
        // Translate the fixed part before appending the variable
        // (email), so English mode never shows Persian (issue 14).
        box.addView(tv(signedIn
                ? I18n.t("حساب موزیلا: ")
                        + (email.isEmpty() ? I18n.t("وارد شده") : email)
                : I18n.t("هنوز وارد حساب موزیلا نشده‌ای"), 14, TXT, true));
        TextView note = tv(I18n.t("غیررسمی؛ با حساب خودت، ماهانه ۵۰ گیگ رایگان. "
                + "رمزت فقط در صفحه‌ی خود موزیلا وارد می‌شود."), 12, MUTED, false);
        note.setPadding(0, dp(4), 0, dp(10));
        box.addView(note);
        // Country + last error via Store only (issues 5/6): the old
        // panel read/wrote hamid_vpn_pro while the service used the
        // Store file, so they never saw each other's values.
        String ffErr = VpnEngineService.firefoxLastError;
        if (ffErr == null || ffErr.isEmpty()) {
            ffErr = Store.firefoxLastError(this);
        }
        if (ffErr != null && !ffErr.isEmpty()) {
            TextView err = tv(I18n.t("آخرین خطا: ") + I18n.t(ffErr), 12,
                    Color.parseColor("#FF9D9D"), false);
            err.setPadding(0, 0, 0, dp(10));
            box.addView(err);
        }
        if (!VpnEngineService.firefoxQuota.isEmpty()) {
            TextView q = tv(I18n.t("سهمیه‌ی باقی‌مانده: ")
                    + VpnEngineService.firefoxQuota, 13, VIOLET, true);
            q.setPadding(0, 0, 0, dp(10));
            box.addView(q);
        }
        LinearLayout login = primaryButton(
                signedIn ? "ورود دوباره با موزیلا" : "ورود با حساب موزیلا", -1);
        login.setOnClickListener(v -> startActivityForResult(
                new Intent(this, FirefoxLoginActivity.class), REQ_FIREFOX));
        box.addView(login);
        if (!signedIn) {
            TextView googleNote = tv(I18n.t(
                    "ورود با گوگل ممکن است توسط گوگل داخل اپ مسدود شود؛ "
                    + "اگر نشد با ایمیل و رمز موزیلا وارد شو."),
                    12, MUTED, false);
            googleNote.setPadding(0, dp(8), 0, dp(2));
            googleNote.setLineSpacing(dp(3), 1f);
            box.addView(googleNote);
        }
        LinearLayout paste = outlineButton("چسباندن توکن نشست (پیشرفته)", -1);
        paste.setOnClickListener(v -> pasteFirefoxTokenDialog());
        box.addView(paste);
        if (signedIn) {
            LinearLayout out = outlineButton("خروج از حساب موزیلا", -1);
            out.setOnClickListener(v -> {
                Store.clearFirefoxSession(this);
                toast("از حساب موزیلا خارج شدی");
                refreshFirefoxPanel();
            });
            box.addView(out);
        }
        String country = Store.firefoxCountry(this);
        if (country == null) country = "";
        String display = country.isEmpty() ? I18n.t("انتخاب خودکار")
                : new Locale("", country).getDisplayCountry(
                        I18n.EN ? Locale.ENGLISH : new Locale("fa"));
        LinearLayout countries = outlineButton(
                (I18n.EN ? "Country and ping" : "کشور و پینگ") + "  ·  " + display, -1);
        countries.setOnClickListener(v -> startActivity(
                new Intent(this, FirefoxCountriesActivity.class)));
        box.addView(countries);
        return box;
    }

    private void pasteFirefoxTokenDialog() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setLayoutDirection(dir());
        content.addView(sheetHead(5, "توکن نشست موزیلا",
                "توکن ۶۴ کاراکتری نشست فایرفاکس را بچسبان."));
        EditText input = new EditText(this);
        input.setHint("sessionToken (64 hex)");
        input.setHintTextColor(FAINT);
        input.setTextColor(TXT);
        input.setTextSize(13);
        input.setTextDirection(View.TEXT_DIRECTION_LTR);
        content.addView(input);
        final Dialog[] holder = new Dialog[1];
        LinearLayout save = primaryButton("ذخیره", -1);
        save.setOnClickListener(v -> {
            String token = input.getText().toString().trim();
            if (FirefoxAuth.isSessionToken(token)) {
                boolean saved = Store.saveFirefoxSession(this, token, "");
                if (saved && token.equals(Store.firefoxSession(this))) {
                    toast("توکن ذخیره شد ✅");
                    if (holder[0] != null) holder[0].dismiss();
                    refreshFirefoxPanel();
                } else {
                    toast("ذخیره‌ی توکن ناموفق بود؛ دوباره تلاش کن");
                }
            } else {
                toast("توکن معتبر نیست");
            }
        });
        content.addView(save);
        holder[0] = showSheet(content);
    }

    // ---------- advanced sub-page ----------

    private View advancedTab() {
        LinearLayout page = new LinearLayout(this);
        FrameLayout back = circleBtn(chevBack(), VIOLET);
        back.setOnClickListener(v -> {
            advancedOpen = false;
            showTab(1);
        });
        page.addView(pageHeader("تنظیمات پیشرفته", "موتور اتصال", back));

        page.addView(sectionLabel("حالت کاربری"));
        LinearLayout modeGroup = card();
        modeGroup.setPadding(dp(10), dp(6), dp(10), dp(6));
        String[][] modes = {{"simple", "ساده", "اتصال با یک لمس و رابط خلوت"},
                {"pro", "حرفه‌ای", "تنظیمات تخصصی و اطلاعات کامل"}};
        for (String[] m : modes) {
            boolean selected = proMode() == "pro".equals(m[0]);
            LinearLayout cell = row();
            cell.setPadding(dp(12), dp(13), dp(12), dp(13));
            if (selected) {
                GradientDrawable sel = new GradientDrawable();
                sel.setColor(Color.parseColor("#2A1E52"));
                sel.setCornerRadius(dp(18));
                cell.setBackground(sel);
            }
            cell.addView(new UiViews.RadioView(this, selected),
                    new LinearLayout.LayoutParams(dp(28), dp(28)));
            LinearLayout mt = new LinearLayout(this);
            mt.setOrientation(LinearLayout.VERTICAL);
            mt.setLayoutDirection(dir());
            mt.setPadding(0, 0, dp(14), 0);
            mt.addView(tv(m[1], 15, selected ? VIOLET : TXT, true));
            mt.addView(tv(m[2], 12, MUTED, false));
            cell.addView(mt, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            cell.setOnClickListener(v -> {
                prefs().edit().putBoolean("pro_mode", "pro".equals(m[0])).apply();
                showTab(1);
            });
            modeGroup.addView(cell);
        }
        page.addView(modeGroup);
        page.addView(sectionLabel("اتصال"));
        LinearLayout scanLabel = row();
        scanLabel.setPadding(dp(20), dp(6), dp(20), dp(6));
        IconView radar = new IconView(this, IconView.SCAN, VIOLET);
        scanLabel.addView(radar, new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView scanTitle = tv("حالت اسکن endpoint", 15, TXT, true);
        scanTitle.setPadding(0, 0, dp(8), 0);
        scanLabel.addView(scanTitle);
        page.addView(scanLabel);

        String[][] scans = {
                {"turbo", "سریع", "Turbo"},
                {"balanced", "متعادل", "Balanced"},
                {"thorough", "کامل", "Thorough"},
                {"verified", "تأییدشده", "Verified"},
                {"ironclad", "اتصال آزمایشی", "Ironclad"},
        };
        LinearLayout group = card();
        group.setPadding(dp(10), dp(6), dp(10), dp(6));
        for (int i = 0; i < scans.length; i++) {
            String[] s = scans[i];
            boolean selected = s[0].equals(scanMode());
            LinearLayout cell = row();
            cell.setPadding(dp(12), dp(15), dp(12), dp(15));
            if (selected) {
                GradientDrawable sel = new GradientDrawable();
                sel.setColor(Color.parseColor("#2A1E52"));
                sel.setCornerRadius(dp(18));
                cell.setBackground(sel);
            }
            cell.addView(new UiViews.RadioView(this, selected),
                    new LinearLayout.LayoutParams(dp(28), dp(28)));
            TextView name = tv(s[1], 15, selected ? VIOLET : TXT, true);
            name.setPadding(0, 0, dp(14), 0);
            cell.addView(name, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView en = tv(s[2], 13, MUTED, false);
            en.setTextDirection(View.TEXT_DIRECTION_LTR);
            cell.addView(en);
            cell.setOnClickListener(v -> {
                prefs().edit().putString("scan", s[0]).apply();
                showTab(1);
            });
            group.addView(cell);
            if (i < scans.length - 1 && !selected
                    && !scans[i + 1][0].equals(scanMode())) {
                View d = new View(this);
                d.setBackgroundColor(Color.parseColor("#2A2050"));
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
                dlp.setMargins(dp(12), 0, dp(54), 0);
                group.addView(d, dlp);
            }
        }
        page.addView(group);

        page.addView(sectionLabel("کشور خروجی"));
        // Psiphon exit country selector (expandable).
        LinearLayout regionCard = card();
        regionCard.setPadding(dp(18), dp(8), dp(18), dp(8));
        LinearLayout regionRow = row();
        regionRow.setPadding(0, dp(8), 0, dp(8));
        regionRow.addView(iconTile(IconView.GLOBE, VIOLET, CARD2),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView regionTitle = tv("کشور خروجی سایفون", 15, TXT, true);
        regionTitle.setPadding(0, 0, dp(14), 0);
        regionRow.addView(regionTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String curRegion = prefs().getString("psiphon_region", "");
        TextView regionVal = tv(curRegion.isEmpty() ? "خودکار"
                : ScanPlan.regionLabelFa(curRegion), 14, VIOLET, true);
        regionRow.addView(regionVal);
        IconView regionChev = new IconView(this,
                regionOpen ? IconView.CHEV_U : IconView.CHEV_D, FAINT);
        LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        rcLp.setMargins(0, 0, dp(8), 0);
        regionRow.addView(regionChev, rcLp);
        regionRow.setOnClickListener(v -> {
            regionOpen = !regionOpen;
            showTab(1);
        });
        regionCard.addView(regionRow);
        if (regionOpen) {
            for (String[] r : ScanPlan.psiphonRegions()) {
                boolean selected = r[0].equals(curRegion);
                LinearLayout cell = row();
                cell.setPadding(dp(10), dp(11), dp(10), dp(11));
                if (selected) {
                    GradientDrawable sel = new GradientDrawable();
                    sel.setColor(Color.parseColor("#2A1E52"));
                    sel.setCornerRadius(dp(16));
                    cell.setBackground(sel);
                }
                if (!r[0].isEmpty()) {
                    UiViews.FlagView fv = new UiViews.FlagView(this);
                    fv.setCode(r[0]);
                    cell.addView(fv, new LinearLayout.LayoutParams(dp(30), dp(30)));
                } else {
                    cell.addView(iconTile(IconView.GLOBE, VIOLET, CARD2),
                            new LinearLayout.LayoutParams(dp(30), dp(30)));
                }
                TextView name = tv(r[1], 14, selected ? VIOLET : TXT, selected);
                name.setPadding(0, 0, dp(12), 0);
                cell.addView(name, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                cell.addView(new UiViews.RadioView(this, selected),
                        new LinearLayout.LayoutParams(dp(24), dp(24)));
                cell.setOnClickListener(v -> {
                    prefs().edit().putString("psiphon_region", r[0]).apply();
                    regionOpen = false;
                    showTab(1);
                });
                regionCard.addView(cell);
            }
        }
        page.addView(regionCard);

        page.addView(sectionLabel("برنامه"));
        // Language selector (v2.9): Persian default, English optional.
        LinearLayout langLabel = row();
        langLabel.setPadding(dp(20), dp(14), dp(20), dp(6));
        IconView globe = new IconView(this, IconView.GLOBE, VIOLET);
        langLabel.addView(globe, new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView langTitle = tv(I18n.EN ? "Language" : "زبان برنامه",
                15, TXT, true);
        langTitle.setPadding(0, 0, dp(8), 0);
        langLabel.addView(langTitle);
        page.addView(langLabel);
        LinearLayout langGroup = card();
        langGroup.setPadding(dp(10), dp(6), dp(10), dp(6));
        String[][] langs = {{"fa", "فارسی"}, {"en", "English"}};
        for (String[] lg : langs) {
            boolean selected = lg[0].equals(prefs().getString("lang", "fa"));
            LinearLayout cell = row();
            cell.setPadding(dp(12), dp(15), dp(12), dp(15));
            if (selected) {
                GradientDrawable sel = new GradientDrawable();
                sel.setColor(Color.parseColor("#2A1E52"));
                sel.setCornerRadius(dp(18));
                cell.setBackground(sel);
            }
            cell.addView(new UiViews.RadioView(this, selected),
                    new LinearLayout.LayoutParams(dp(28), dp(28)));
            TextView name = tv(lg[1], 15, selected ? VIOLET : TXT, true);
            name.setPadding(0, 0, dp(14), 0);
            cell.addView(name, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            cell.setOnClickListener(v -> {
                if (lg[0].equals(prefs().getString("lang", "fa"))) return;
                prefs().edit().putString("lang", lg[0]).apply();
                I18n.EN = "en".equals(lg[0]);
                recreate();
            });
            langGroup.addView(cell);
        }
        page.addView(langGroup);

        LinearLayout rescan = primaryButton("اسکن دوباره و اتصال", IconView.SCAN);
        rescan.setOnClickListener(v -> startConnect(engine(), true, false));
        page.addView(rescan);

        LinearLayout actions = card();
        actions.setPadding(dp(18), dp(6), dp(18), dp(6));
        LinearLayout logRow = row();
        logRow.setPadding(dp(4), dp(13), dp(4), dp(13));
        logRow.addView(iconTile(IconView.PING, VIOLET, CARD2),
                new LinearLayout.LayoutParams(dp(46), dp(46)));
        TextView logName = tv("لاگ و عیب‌یابی", 15, TXT, true);
        logName.setPadding(0, 0, dp(14), 0);
        logRow.addView(logName, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        logRow.addView(new IconView(this, chevFwd(), FAINT),
                new LinearLayout.LayoutParams(dp(18), dp(18)));
        logRow.setOnClickListener(v -> showTab(5));
        actions.addView(logRow);
        View d = new View(this);
        d.setBackgroundColor(Color.parseColor("#2A2050"));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        dlp.setMargins(dp(28), 0, dp(64), 0);
        actions.addView(d, dlp);
        LinearLayout keyRow = row();
        keyRow.setPadding(dp(4), dp(13), dp(4), dp(13));
        keyRow.addView(iconTile(IconView.KEY, VIOLET, CARD2),
                new LinearLayout.LayoutParams(dp(46), dp(46)));
        TextView keyName = tv("ساخت کلید جدید WARP", 15, TXT, true);
        keyName.setPadding(0, 0, dp(14), 0);
        keyRow.addView(keyName, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        keyRow.addView(new IconView(this, chevFwd(), FAINT),
                new LinearLayout.LayoutParams(dp(18), dp(18)));
        keyRow.setOnClickListener(v -> newKeyDialog());
        actions.addView(keyRow);
        page.addView(actions);

        LinearLayout note = row();
        note.setGravity(Gravity.CENTER);
        note.setPadding(dp(16), dp(12), dp(16), dp(2));
        IconView lock = new IconView(this, IconView.LOCK, MUTED);
        note.addView(lock, new LinearLayout.LayoutParams(dp(16), dp(16)));
        TextView noteTv = tv("کلید وارپ روی همین دستگاه ذخیره می‌شود.", 12, MUTED, false);
        noteTv.setPadding(0, 0, dp(7), 0);
        note.addView(noteTv);
        page.addView(note);
        page.addView(linksRow());
        page.addView(copyright());
        return scroll(page);
    }

    // ---------- speed tab ----------

    private UiViews.GaugeView gaugeView;
    private TextView gaugeLabelTv, gaugeValueTv, speedPillTv, speedNoteTv;
    private TextView statDownTv, statUpTv, statPingTv;
    private LinearLayout speedBtn;
    private TextView speedBtnLabel;
    private boolean speedRunning = false;
    private boolean speedDone = false;
    // Last measured values (-1 = none yet), kept across tab
    // switches so rebuilding the speed/home tabs shows the same
    // result instead of resetting the gauge/stats to zero while
    // the pill still says "completed".
    private double lastDownMbps = -1, lastUpMbps = -1;
    private long lastPingMs = -1;

    private String homeSpeedLabelText() {
        String base = I18n.t("تست سرعت مسیر فعلی");
        if (!speedDone || lastDownMbps < 0) return base;
        return base + " · ↓ " + faNum(Math.round(lastDownMbps * 10) / 10.0)
                + " Mbps";
    }

    private View speedTab() {
        LinearLayout page = new LinearLayout(this);
        LinearLayout pill = row();
        pill.setBackground(glassBg(Color.parseColor("#CC141625"), 999,
                Color.argb(120, Color.red(TEAL), Color.green(TEAL), Color.blue(TEAL))));
        pill.setPadding(dp(13), dp(7), dp(13), dp(7));
        speedPillTv = tv(speedRunning ? "در حال تست"
                : speedDone ? "تکمیل شد" : "آماده برای تست", 12, TEAL, true);
        pill.addView(speedPillTv);
        IconView pillCheck = new IconView(this, IconView.CHECK, TEAL);
        LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(dp(15), dp(15));
        pcLp.setMargins(0, 0, dp(6), 0);
        pill.addView(pillCheck, pcLp);
        page.addView(pageHeader("تست سرعت", "کیفیت اتصال در مسیر فعلی", pill));

        FrameLayout gaugeBox = new FrameLayout(this);
        gaugeBox.setLayoutDirection(dir());
        gaugeView = new UiViews.GaugeView(this);
        if (lastDownMbps >= 0) gaugeView.setValue(lastDownMbps);
        gaugeBox.addView(gaugeView, match());
        LinearLayout gaugeCenter = new LinearLayout(this);
        gaugeCenter.setOrientation(LinearLayout.VERTICAL);
        gaugeCenter.setLayoutDirection(dir());
        gaugeCenter.setGravity(Gravity.CENTER);
        LinearLayout gaugeLabelRow = row();
        gaugeLabelRow.setGravity(Gravity.CENTER);
        IconView gArrow = new IconView(this, IconView.DOWNLOAD, TEAL);
        gaugeLabelRow.addView(gArrow, new LinearLayout.LayoutParams(dp(16), dp(16)));
        gaugeLabelTv = tv("دانلود", 14, TEAL, true);
        gaugeLabelTv.setPadding(0, 0, dp(6), 0);
        gaugeLabelRow.addView(gaugeLabelTv);
        gaugeCenter.addView(gaugeLabelRow);
        gaugeValueTv = tv(lastDownMbps >= 0
                ? faNum(Math.round(lastDownMbps * 10) / 10.0) : "0",
                56, TXT, true);
        gaugeValueTv.setGravity(Gravity.CENTER);
        gaugeValueTv.setTextDirection(View.TEXT_DIRECTION_LTR);
        gaugeCenter.addView(gaugeValueTv);
        TextView mbps = tv("Mbps", 15, VIOLET, false);
        mbps.setGravity(Gravity.CENTER);
        mbps.setTextDirection(View.TEXT_DIRECTION_LTR);
        gaugeCenter.addView(mbps);
        FrameLayout.LayoutParams gcLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gcLp.gravity = Gravity.CENTER;
        gcLp.setMargins(0, dp(30), 0, 0);
        gaugeBox.addView(gaugeCenter, gcLp);
        LinearLayout.LayoutParams gbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(330));
        gbLp.setMargins(dp(16), dp(2), dp(16), dp(2));
        page.addView(gaugeBox, gbLp);

        LinearLayout stats = card();
        LinearLayout statsRow = row();
        statsRow.setGravity(Gravity.TOP);
        statDownTv = statCell(statsRow, "دانلود", IconView.DOWNLOAD, TEAL, "Mbps");
        View sd1 = statDivider();
        statsRow.addView(sd1);
        statUpTv = statCell(statsRow, "آپلود", IconView.UPLOAD, VIOLET, "Mbps");
        View sd2 = statDivider();
        statsRow.addView(sd2);
        statPingTv = statCell(statsRow, "پینگ", IconView.PING, BLUE, "ms");
        if (lastDownMbps >= 0) {
            statDownTv.setText(faNum(Math.round(lastDownMbps * 10) / 10.0));
        }
        if (lastUpMbps >= 0) {
            statUpTv.setText(faNum(Math.round(lastUpMbps * 10) / 10.0));
        }
        if (lastPingMs >= 0) statPingTv.setText(faNum(lastPingMs));
        stats.addView(statsRow);
        page.addView(stats);

        LinearLayout route = card();
        LinearLayout routeRow = row();
        routeRow.addView(iconTile(IconView.WIFI, VIOLET, CARD2),
                new LinearLayout.LayoutParams(dp(50), dp(50)));
        LinearLayout routeTexts = new LinearLayout(this);
        routeTexts.setOrientation(LinearLayout.VERTICAL);
        routeTexts.setLayoutDirection(dir());
        routeTexts.setPadding(0, 0, dp(14), 0);
        routeTexts.addView(tv("مسیر تست", 12, MUTED, false));
        routeTexts.addView(tv(VpnEngineService.running
                ? "VPN · " + I18n.t(VpnEngineService.engineLabel)
                : "اینترنت مستقیم", 16, TXT, true));
        routeRow.addView(routeTexts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout routePill = row();
        routePill.setBackground(glassBg(CARD2, 999, BORDER));
        routePill.setPadding(dp(12), dp(6), dp(12), dp(6));
        routePill.addView(tv(VpnEngineService.running
                ? "VPN متصل است" : "VPN قطع است", 12, MUTED, false));
        routeRow.addView(routePill);
        route.addView(routeRow);
        page.addView(route);

        speedBtn = primaryButton(speedDone ? "تست دوباره" : "شروع تست سرعت",
                speedDone ? IconView.REFRESH : IconView.PLAY);
        speedBtnLabel = (TextView) speedBtn.getChildAt(0);
        speedBtn.setOnClickListener(v -> {
            if (!speedRunning) runSpeedTest();
        });
        page.addView(speedBtn);

        LinearLayout note = row();
        note.setGravity(Gravity.CENTER);
        note.setPadding(dp(16), dp(8), dp(16), dp(2));
        IconView clock = new IconView(this, IconView.CLOCK, MUTED);
        note.addView(clock, new LinearLayout.LayoutParams(dp(16), dp(16)));
        speedNoteTv = tv(speedDone ? "آخرین تست سرعت"
                : "زمان تست به سرعت اتصال بستگی دارد.", 12, MUTED, false);
        speedNoteTv.setPadding(0, 0, dp(7), 0);
        note.addView(speedNoteTv);
        page.addView(note);
        return scroll(page);
    }

    private View statDivider() {
        View d = new View(this);
        d.setBackgroundColor(Color.parseColor("#2A2050"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Math.max(1, dp(1)), dp(76));
        lp.setMargins(dp(6), dp(4), dp(6), dp(4));
        d.setLayoutParams(lp);
        return d;
    }

    private TextView statCell(LinearLayout parent, String label, int icon,
                              int color, String unit) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setLayoutDirection(dir());
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout labelRow = row();
        labelRow.setGravity(Gravity.CENTER);
        IconView iv = new IconView(this, icon, color);
        labelRow.addView(iv, new LinearLayout.LayoutParams(dp(16), dp(16)));
        TextView lt = tv(label, 13, color, true);
        lt.setPadding(0, 0, dp(6), 0);
        labelRow.addView(lt);
        cell.addView(labelRow);
        TextView val = tv("—", 26, TXT, true);
        val.setGravity(Gravity.CENTER);
        val.setTextDirection(View.TEXT_DIRECTION_LTR);
        val.setPadding(0, dp(5), 0, 0);
        cell.addView(val);
        TextView ut = tv(unit, 12, MUTED, false);
        ut.setGravity(Gravity.CENTER);
        ut.setTextDirection(View.TEXT_DIRECTION_LTR);
        cell.addView(ut);
        parent.addView(cell, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return val;
    }

    private void runSpeedTest() {
        speedRunning = true;
        speedDone = false;
        if (speedPillTv != null) speedPillTv.setText(I18n.t("در حال تست"));
        if (speedBtnLabel != null) speedBtnLabel.setText(I18n.t("در حال تست…"));
        if (gaugeLabelTv != null) gaugeLabelTv.setText(I18n.t("دانلود"));
        int socks = VpnEngineService.running ? ConfigBuilder.SOCKS_PORT : 0;
        new Thread(() -> {
            try {
                long ping = NetUtil.pingMedian(socks, 3);
                runOnUiThread(() -> {
                    lastPingMs = ping;
                    if (statPingTv != null) {
                        statPingTv.setText(ping < 0 ? "—" : faNum(ping));
                    }
                });
                double down = NetUtil.downloadMbps(socks, mbps ->
                        runOnUiThread(() -> {
                            lastDownMbps = mbps;
                            if (gaugeView != null) gaugeView.setValue(mbps);
                            if (gaugeValueTv != null) {
                                gaugeValueTv.setText(faNum(
                                        Math.round(mbps * 10) / 10.0));
                            }
                            if (statDownTv != null) {
                                statDownTv.setText(faNum(
                                        Math.round(mbps * 10) / 10.0));
                            }
                        }));
                runOnUiThread(() -> {
                    lastDownMbps = down;
                    if (gaugeView != null) gaugeView.setValue(down);
                    if (gaugeValueTv != null) {
                        gaugeValueTv.setText(faNum(Math.round(down * 10) / 10.0));
                    }
                    if (statDownTv != null) {
                        statDownTv.setText(faNum(Math.round(down * 10) / 10.0));
                    }
                    if (gaugeLabelTv != null) gaugeLabelTv.setText(I18n.t("آپلود"));
                });
                double up = NetUtil.uploadMbps(socks, mbps ->
                        runOnUiThread(() -> {
                            lastUpMbps = mbps;
                            if (gaugeView != null) gaugeView.setValue(mbps);
                            if (gaugeValueTv != null) {
                                gaugeValueTv.setText(faNum(
                                        Math.round(mbps * 10) / 10.0));
                            }
                            if (statUpTv != null) {
                                statUpTv.setText(faNum(
                                        Math.round(mbps * 10) / 10.0));
                            }
                        }));
                runOnUiThread(() -> {
                    lastUpMbps = up;
                    lastDownMbps = down;
                    if (statUpTv != null) {
                        statUpTv.setText(faNum(Math.round(up * 10) / 10.0));
                    }
                    if (gaugeLabelTv != null) gaugeLabelTv.setText(I18n.t("دانلود"));
                    if (gaugeView != null) gaugeView.setValue(down);
                    if (gaugeValueTv != null) {
                        gaugeValueTv.setText(faNum(Math.round(down * 10) / 10.0));
                    }
                });
                speedDone = true;
            } catch (Exception e) {
                runOnUiThread(() -> toast(I18n.t("تست سرعت ناموفق: ") + e.getMessage()));
            } finally {
                speedRunning = false;
                runOnUiThread(() -> {
                    if (speedPillTv != null) {
                        speedPillTv.setText(speedDone ? I18n.t("تکمیل شد") : I18n.t("آماده برای تست"));
                    }
                    if (speedBtnLabel != null) {
                        speedBtnLabel.setText(speedDone ? I18n.t("تست دوباره") : I18n.t("شروع تست سرعت"));
                    }
                    if (speedNoteTv != null && speedDone) {
                        speedNoteTv.setText(I18n.t("آخرین تست سرعت"));
                    }
                    if (homeSpeedLabelTv != null) {
                        homeSpeedLabelTv.setText(homeSpeedLabelText());
                    }
                });
            }
        }, "speed-test").start();
    }

    // ---------- guide tab ----------

    private View guideTab() {
        LinearLayout page = new LinearLayout(this);
        UiViews.ArtView book = new UiViews.ArtView(this, 1);
        book.setLayoutParams(new LinearLayout.LayoutParams(dp(84), dp(84)));
        page.addView(pageHeader("راهنما", "شروع سریع و پاسخ به پرسش‌ها", book));

        // Quick start gradient card with numbered steps.
        LinearLayout quick = new LinearLayout(this);
        quick.setOrientation(LinearLayout.VERTICAL);
        quick.setLayoutDirection(dir());
        GradientDrawable quickBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#3D2A75"), Color.parseColor("#1B1E33")});
        quickBg.setCornerRadius(dp(26));
        quickBg.setStroke(Math.max(1, dp(1)), BORDER);
        quick.setBackground(quickBg);
        quick.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams quickLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        quickLp.setMargins(dp(16), dp(6), dp(16), dp(6));
        quick.setLayoutParams(quickLp);
        LinearLayout quickHead = row();
        IconView rocket = new IconView(this, IconView.ROCKET, VIOLET);
        quickHead.addView(rocket, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView quickTitle = tv("شروع سریع", 17, TXT, true);
        quickTitle.setPadding(0, 0, dp(10), 0);
        quickHead.addView(quickTitle);
        quick.addView(quickHead);
        String[] steps = {
                "در بخش موتورها، «انتخاب خودکار» را فعال کن.",
                "در صفحهٔ اصلی، دکمهٔ اتصال را لمس کن.",
                "در پیام اندروید، اجازهٔ اتصال VPN را بده.",
        };
        for (int i = 0; i < steps.length; i++) {
            LinearLayout step = row();
            step.setPadding(0, dp(11), 0, dp(2));
            FrameLayout num = new FrameLayout(this);
            GradientDrawable numBg = new GradientDrawable();
            numBg.setShape(GradientDrawable.OVAL);
            numBg.setColor(Color.parseColor("#3A2A6E"));
            num.setBackground(numBg);
            TextView numTv = tv(faNum(i + 1), 13, VIOLET, true);
            numTv.setGravity(Gravity.CENTER);
            num.addView(numTv, match());
            step.addView(num, new LinearLayout.LayoutParams(dp(34), dp(34)));
            TextView stepTv = tv(steps[i], 14, TXT, false);
            stepTv.setPadding(0, 0, dp(13), 0);
            stepTv.setLineSpacing(dp(3), 1f);
            step.addView(stepTv, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            quick.addView(step);
        }
        page.addView(quick);

        TextView faqLabel = tv("پرسش‌های متداول", 15, TXT, true);
        faqLabel.setPadding(dp(20), dp(14), dp(20), dp(4));
        page.addView(faqLabel);

        String[][] faqs = {
                {I18n.t("تفاوت موتورهای اتصال چیست؟"), String.valueOf(IconView.ENGINE),
                        I18n.t("سایفون (بدون کلید وارپ)، سایفون روی وارپ (PoW)، وارپ روی سایفون ")
                                + I18n.t("(ثبت و اسکن از مسیر سایفون)، MASQUE روی HTTP/3 و HTTP/2، ")
                                + I18n.t("WARP روی WireGuard، Aether gool و Xray با کانفیگ خودت. ")
                                + I18n.t("حالت خودکار به‌ترتیب مسیرها را امتحان می‌کند و هرکدام واقعاً جواب داد همان وصل می‌شود.")},
                {I18n.t("اگر اتصال برقرار نشد چه کار کنم؟"), String.valueOf(IconView.WIFI),
                        I18n.t("اول بین وای‌فای و اینترنت همراه جابه‌جا شو. اگر باز هم وصل ")
                                + I18n.t("نشد، از بخش لاگ «تشخیص خودکار» را اجرا کن. اتصال چندمرحله‌ای است: ")
                                + I18n.t("اول endpoint ذخیره‌شده، بعد MASQUE روی TCP با فرگمنت، بعد اسکن کامل؛ ")
                                + I18n.t("پیشرفت هر مرحله روی صفحه‌ی اصلی دیده می‌شود. ساخت کلید جدید آخرین راه است.")},
                {I18n.t("اگر کلید یا مسیر پیدا نشد چه کار کنم؟"), String.valueOf(IconView.KEY),
                        I18n.t("اول از تب «لاگ» دکمه‌ی «تشخیص خودکار» را بزن و گزارشش را بفرست. ")
                                + I18n.t("بعد موتور «سایفون» تنها و «خودکار» را امتحان کن. اگر باز هم وصل نشد، لاگ عیب‌یابی را کپی یا ")
                                + I18n.t("اشتراک‌گذاری کن و بفرست تا علت دقیق معلوم شود (کلیدها در لاگ ماسک می‌شوند).")},
                {I18n.t("چطور پینگ را کمتر کنم؟"), String.valueOf(IconView.GAUGE),
                        I18n.t("«کمترین پینگ» در صفحه‌ی اصلی اسکن تازه انجام می‌دهد و بهترین endpoint/کانفیگ را انتخاب می‌کند. ")
                                + I18n.t("حالت اسکن «متعادل» چند گزینه را می‌سنجد و بهترین پینگ را برمی‌دارد.")},
                {I18n.t("چطور کانفیگ Xray اضافه کنم؟"), String.valueOf(IconView.QR),
                        I18n.t("در تب پروفایل با «اسکن کد QR» کد را با دوربین اسکن کن، یا لینک vless/vmess/trojan/ss یا لینک اشتراک را بچسبان.")},
        };
        LinearLayout faqCard = card();
        faqCard.setPadding(dp(18), dp(6), dp(18), dp(6));
        for (int i = 0; i < faqs.length; i++) {
            final int idx = i;
            boolean open = guideOpen == i;
            LinearLayout qRow = row();
            qRow.setPadding(dp(4), dp(15), dp(4), dp(15));
            IconView qIcon = new IconView(this,
                    Integer.parseInt(faqs[i][1]), VIOLET);
            qRow.addView(qIcon, new LinearLayout.LayoutParams(dp(22), dp(22)));
            TextView q = tv(faqs[i][0], 14, open ? VIOLET : TXT, true);
            q.setPadding(0, 0, dp(12), 0);
            qRow.addView(q, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            IconView chev = new IconView(this,
                    open ? IconView.CHEV_U : IconView.CHEV_D, FAINT);
            qRow.addView(chev, new LinearLayout.LayoutParams(dp(18), dp(18)));
            qRow.setOnClickListener(v -> {
                guideOpen = guideOpen == idx ? -1 : idx;
                showTab(3);
            });
            faqCard.addView(qRow);
            if (open) {
                TextView body = tv(faqs[i][2], 13, MUTED, false);
                body.setLineSpacing(dp(5), 1f);
                body.setPadding(dp(6), 0, dp(38), dp(14));
                faqCard.addView(body);
            }
            if (i < faqs.length - 1) {
                View d = new View(this);
                d.setBackgroundColor(Color.parseColor("#2A2050"));
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
                dlp.setMargins(dp(28), 0, dp(38), 0);
                faqCard.addView(d, dlp);
            }
        }
        page.addView(faqCard);

        // About & licenses expandable row.
        LinearLayout about = card();
        LinearLayout aboutRow = row();
        aboutRow.addView(iconTile(IconView.INFO, VIOLET, CARD2),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout aboutTexts = new LinearLayout(this);
        aboutTexts.setOrientation(LinearLayout.VERTICAL);
        aboutTexts.setLayoutDirection(dir());
        aboutTexts.setPadding(0, 0, dp(14), 0);
        aboutTexts.addView(tv(I18n.t("درباره و مجوزها"), 15, TXT, true));
        TextView aboutSub = tv(I18n.t("منابع، روش‌های اتصال و نسخهٔ برنامه"), 12, MUTED, false);
        aboutSub.setPadding(0, dp(2), 0, 0);
        aboutTexts.addView(aboutSub);
        aboutRow.addView(aboutTexts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        aboutRow.addView(new IconView(this,
                        aboutOpen ? IconView.CHEV_U : chevFwd(), FAINT),
                new LinearLayout.LayoutParams(dp(18), dp(18)));
        aboutRow.setOnClickListener(v -> {
            aboutOpen = !aboutOpen;
            showTab(3);
        });
        about.addView(aboutRow);
        if (aboutOpen) {
            TextView body = tv(
                    I18n.t("Hex Pro VPN نسخه‌ی ") + faNum(appVersionName()) + "\n"
                            + COPYRIGHT + "\n\n"
                            + I18n.t("ایده‌ی ترتیب اتصال MASQUE (HTTP/2، بعد HTTP/3، بعد WireGuard)، ")
                            + I18n.t("اسکن سریع با پوشش gfw، پورت‌های محلی آزاد و تأیید خروجی با trace و ")
                            + I18n.t("generate_204 با الهام از پروژه‌ی LML VPN گرفته شده (GPL-3.0):\n")
                            + "https://github.com/nukesamp-crypto/LML-VPN\n"
                            + I18n.t("از آن پروژه کدی برداشته نشده؛ فقط ایده‌ی روش اتصال است.\n\n")
                            + I18n.t("روش fallback مرحله‌ای و نمایش مسیر زنده‌ی اتصال با الهام از پروژه‌ی ")
                            + I18n.t("UAC SNI Spoofer for Android گرفته شده (AGPL-3.0):\n")
                            + "https://github.com/Floxu1/UAC-SNI-Spoofer-Android\n"
                            + I18n.t("از آن پروژه کدی برداشته نشده؛ فقط ایده‌ی روش اتصال است.\n\n")
                            + I18n.t("هسته‌ی Aether v2.5.0 از CluvexStudio (AGPL-3.0):\n")
                            + "https://github.com/CluvexStudio/Aether\n"
                            + I18n.t("متن کامل لایسنس و اطلاعیه‌های شخص ثالث داخل اپ (assets/licenses) هست و ")
                            + I18n.t("سورس Aether از همان نشانی در دسترس است.\n")
                            + I18n.t("تونل سایفون: psiphon-tunnel-core از Psiphon Inc. (GPL-3.0)، ")
                            + I18n.t("همراه باینری رسمی Aether:\n")
                            + "https://github.com/Psiphon-Labs/psiphon-tunnel-core\n"
                            + I18n.t("هسته‌ی Xray از AndroidLibXrayLite (MPL-2.0):\n")
                            + "https://github.com/2dust/AndroidLibXrayLite\n"
                            + I18n.t("خواندن QR با کتابخانه‌ی ZXing (Apache-2.0):\n")
                            + "https://github.com/zxing/zxing\n"
                            + I18n.t("این اپ رسمی Cloudflare نیست و به آن وابسته نیست."),
                    12, MUTED, false);
            body.setLineSpacing(dp(4), 1f);
            body.setPadding(0, dp(12), 0, dp(2));
            about.addView(body);
        }
        page.addView(about);
        page.addView(linksRow());
        page.addView(copyright());
        return scroll(page);
    }

    // ---------- profiles tab ----------

    private View profilesTab() {
        profilePingViews.clear();
        LinearLayout page = new LinearLayout(this);
        FrameLayout addBtn = circleBtn(IconView.PLUS, VIOLET);
        addBtn.setOnClickListener(v -> addProfileDialog());
        page.addView(pageHeader("پروفایل‌های Xray",
                "مدیریت کانفیگ‌ها و لینک‌های اشتراک", addBtn));

        if (profiles.isEmpty()) {
            UiViews.ArtView folder = new UiViews.ArtView(this, 2);
            LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(dp(190), dp(190));
            fLp.gravity = Gravity.CENTER_HORIZONTAL;
            fLp.setMargins(0, dp(18), 0, dp(6));
            folder.setLayoutParams(fLp);
            page.addView(folder);
            TextView emptyTitle = tv("هنوز پروفایلی نداری", 20, TXT, true);
            emptyTitle.setGravity(Gravity.CENTER);
            page.addView(emptyTitle);
            TextView emptySub = tv("برای شروع، کد QR را اسکن کن\nیا لینک اشتراکت را اضافه کن.",
                    13, MUTED, false);
            emptySub.setGravity(Gravity.CENTER);
            emptySub.setLineSpacing(dp(5), 1f);
            emptySub.setPadding(dp(20), dp(8), dp(20), dp(14));
            page.addView(emptySub);
        } else {
            Profile selProfile = selectedProfile();
            String selectedLink = selProfile == null ? "" : selProfile.link;
            for (int i = 0; i < profiles.size(); i++) {
                Profile p = profiles.get(i);
                final String link = p.link;
                boolean isSelected = link != null && link.equals(selectedLink);
                LinearLayout c = card();
                LinearLayout cell = row();
                cell.addView(new UiViews.RadioView(this, isSelected),
                        new LinearLayout.LayoutParams(dp(28), dp(28)));
                LinearLayout texts = new LinearLayout(this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setLayoutDirection(dir());
                texts.setPadding(0, 0, dp(13), 0);
                texts.addView(tv(p.name, 15,
                        isSelected ? VIOLET : TXT, true));
                TextView pingTv2 = tv(pingText(p.ping), 12, MUTED, false);
                pingTv2.setPadding(0, dp(2), 0, 0);
                texts.addView(pingTv2);
                // Row registry by link: ping results update only this
                // row, no tab rebuild, scroll preserved (issue 13).
                List<TextView> rows = profilePingViews.get(link);
                if (rows == null) {
                    rows = new ArrayList<>();
                    profilePingViews.put(link, rows);
                }
                rows.add(pingTv2);
                cell.addView(texts, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                c.addView(cell);
                c.setOnClickListener(v -> {
                    Store.setSelectedLink(this, link);
                    prefs().edit().putString("engine", "xray").apply();
                    showTab(4);
                });
                c.setOnLongClickListener(v -> {
                    deleteProfileDialog(link, p.name);
                    return true;
                });
                page.addView(c);
            }
            TextView hint = tv("برای حذف پروفایل، روی آن نگه دار.",
                    12, FAINT, false);
            hint.setGravity(Gravity.CENTER);
            hint.setPadding(0, dp(2), 0, dp(6));
            page.addView(hint);
        }

        LinearLayout scanQr = primaryButton("اسکن کد QR", IconView.QR);
        scanQr.setOnClickListener(v -> startActivityForResult(
                new Intent(this, QrScanActivity.class), REQ_QR));
        page.addView(scanQr);
        LinearLayout add = outlineButton("افزودن کانفیگ یا لینک اشتراک", IconView.LINK);
        add.setOnClickListener(v -> addProfileDialog());
        page.addView(add);

        LinearLayout pingRow = row();
        pingRow.setGravity(Gravity.CENTER);
        pingRow.setPadding(dp(16), dp(12), dp(16), dp(10));
        IconView pingIcon = new IconView(this, IconView.PING, MUTED);
        pingRow.addView(pingIcon, new LinearLayout.LayoutParams(dp(19), dp(19)));
        TextView pingLabel = tv("تست پینگ همهٔ پروفایل‌ها", 13, MUTED, false);
        pingLabel.setPadding(0, 0, dp(8), 0);
        pingRow.addView(pingLabel);
        pingRow.setOnClickListener(v -> pingAllProfiles());
        page.addView(pingRow);

        LinearLayout info = card();
        LinearLayout infoRow = row();
        IconView infoIcon = new IconView(this, IconView.INFO, VIOLET);
        infoRow.addView(infoIcon, new LinearLayout.LayoutParams(dp(22), dp(22)));
        TextView infoTv = tv("موتورهای WARP، MASQUE و Aether به کانفیگ دستی نیاز ندارند.",
                13, MUTED, false);
        infoTv.setPadding(0, 0, dp(12), 0);
        infoTv.setLineSpacing(dp(4), 1f);
        infoRow.addView(infoTv, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        info.addView(infoRow);
        page.addView(info);
        profilesScroll = scroll(page);
        return profilesScroll;
    }

    private String pingText(long ping) {
        return ping > 0 ? I18n.t("پینگ ") + faNum(ping) + " ms"
                : ping == -2 ? I18n.t("پاسخ نداد") : I18n.t("پینگ تست نشده");
    }

    // ---------- bottom-sheet dialogs ----------

    private Dialog showSheet(LinearLayout content) {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setLayoutDirection(dir());
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#221842"), Color.parseColor("#120B26")});
        bg.setCornerRadii(new float[]{dp(30), dp(30), dp(30), dp(30), 0, 0, 0, 0});
        bg.setStroke(Math.max(1, dp(1)), BORDER);
        sheet.setBackground(bg);
        sheet.setPadding(dp(22), dp(12), dp(22), dp(22));
        View handle = new View(this);
        GradientDrawable handleBg = new GradientDrawable();
        handleBg.setColor(Color.parseColor("#4A3E73"));
        handleBg.setCornerRadius(dp(3));
        handle.setBackground(handleBg);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(52), dp(5));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.setMargins(0, 0, 0, dp(8));
        sheet.addView(handle, hLp);
        FrameLayout close = circleBtn(IconView.CLOSE, MUTED);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        cLp.gravity = Gravity.END;
        close.setLayoutParams(cLp);
        close.setOnClickListener(v -> dialog.dismiss());
        sheet.addView(close);
        sheet.addView(content);
        dialog.setContentView(sheet);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.BOTTOM);
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.WRAP_CONTENT);
            window.setDimAmount(0.72f);
        }
        dialog.show();
        return dialog;
    }

    private LinearLayout sheetHead(int artKind, String title, String subtitle) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setLayoutDirection(dir());
        head.setGravity(Gravity.CENTER_HORIZONTAL);
        UiViews.ArtView art = new UiViews.ArtView(this, artKind);
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(dp(104), dp(104));
        aLp.gravity = Gravity.CENTER_HORIZONTAL;
        art.setLayoutParams(aLp);
        head.addView(art);
        TextView titleTv = tv(title, 22, TXT, true);
        titleTv.setGravity(Gravity.CENTER);
        titleTv.setPadding(0, dp(6), 0, 0);
        head.addView(titleTv);
        if (subtitle != null) {
            TextView sub = tv(subtitle, 13, MUTED, false);
            sub.setGravity(Gravity.CENTER);
            sub.setLineSpacing(dp(5), 1f);
            sub.setPadding(dp(8), dp(7), dp(8), dp(4));
            head.addView(sub);
        }
        return head;
    }

    private void addProfileDialog() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setLayoutDirection(dir());
        content.addView(sheetHead(5, "افزودن کانفیگ",
                "لینک کانفیگ یا اشتراک را وارد کن."));

        LinearLayout inputBox = new LinearLayout(this);
        inputBox.setOrientation(LinearLayout.VERTICAL);
        inputBox.setLayoutDirection(dir());
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(Color.parseColor("#0E0920"));
        inputBg.setCornerRadius(dp(20));
        inputBg.setStroke(Math.max(1, dp(1)), VIOLET_DEEP);
        inputBox.setBackground(inputBg);
        inputBox.setPadding(dp(16), dp(12), dp(16), dp(10));
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ibLp.setMargins(0, dp(14), 0, dp(6));
        inputBox.setLayoutParams(ibLp);
        EditText input = new EditText(this);
        input.setHint("vless://…  /  https://…");
        input.setHintTextColor(FAINT);
        input.setTextColor(TXT);
        input.setTextSize(14);
        input.setBackground(null);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(3);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setTextDirection(View.TEXT_DIRECTION_LTR);
        inputBox.addView(input);
        LinearLayout pasteRow = row();
        pasteRow.setGravity(Gravity.END);
        TextView pasteLabel = tv("چسباندن از کلیپ‌بورد", 12, VIOLET, true);
        pasteRow.addView(pasteLabel);
        IconView pasteIcon = new IconView(this, IconView.CLIPBOARD, VIOLET);
        LinearLayout.LayoutParams piLp = new LinearLayout.LayoutParams(dp(17), dp(17));
        piLp.setMargins(0, 0, dp(6), 0);
        pasteRow.addView(pasteIcon, piLp);
        pasteRow.setPadding(0, dp(6), 0, dp(2));
        pasteRow.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip = cm == null ? null : cm.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0) {
                input.setText(String.valueOf(clip.getItemAt(0).coerceToText(this)));
            } else {
                toast("کلیپ‌بورد خالی است");
            }
        });
        inputBox.addView(pasteRow);
        content.addView(inputBox);

        LinearLayout buttons = row();
        buttons.setPadding(0, dp(10), 0, 0);
        final Dialog[] holder = new Dialog[1];
        LinearLayout addBtn = primaryButton("افزودن", IconView.PLUS);
        ((LinearLayout.LayoutParams) addBtn.getLayoutParams()).setMargins(0, 0, 0, 0);
        addBtn.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f));
        addBtn.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            importText(input.getText().toString());
        });
        buttons.addView(addBtn);
        LinearLayout cancelBtn = outlineButton("لغو", -1);
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cancelLp.setMargins(0, 0, dp(12), 0);
        cancelBtn.setLayoutParams(cancelLp);
        cancelBtn.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
        });
        buttons.addView(cancelBtn);
        content.addView(buttons);
        holder[0] = showSheet(content);
    }

    private void newKeyDialog() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setLayoutDirection(dir());
        content.addView(sheetHead(4, "کلید جدید بسازیم؟",
                I18n.t("با این کار، هویت فعلی WARP پاک می‌شود و دستگاه دوباره ثبت ")
                        + I18n.t("می‌شود. اگر اتصال مشکلی ندارد، نیازی به کلید جدید نیست.")));
        final Dialog[] holder = new Dialog[1];
        LinearLayout confirm = primaryButton("ساخت کلید و اتصال", IconView.KEY);
        ((LinearLayout.LayoutParams) confirm.getLayoutParams())
                .setMargins(0, dp(16), 0, dp(4));
        confirm.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            startConnect(ScanPlan.needsIdentity(engine())
                    ? engine() : "masque", true, true);
        });
        content.addView(confirm);
        LinearLayout cancel = outlineButton("لغو", -1);
        ((LinearLayout.LayoutParams) cancel.getLayoutParams())
                .setMargins(0, dp(6), 0, 0);
        cancel.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
        });
        content.addView(cancel);
        holder[0] = showSheet(content);
    }

    private void deleteProfileDialog(String link, String name) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setLayoutDirection(dir());
        content.addView(sheetHead(2, "حذف پروفایل؟", name));
        final Dialog[] holder = new Dialog[1];
        LinearLayout confirm = primaryButton("حذف", -1);
        ((LinearLayout.LayoutParams) confirm.getLayoutParams())
                .setMargins(0, dp(16), 0, dp(4));
        confirm.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            // Resolve by link at confirm time, not a stale index:
            // deleting another profile keeps the selection; deleting
            // the selected one picks (and shows) a replacement
            // (issue 10).
            Profile selBefore = selectedProfile();
            boolean wasSelected = selBefore != null
                    && link != null && link.equals(selBefore.link);
            int idx = -1;
            for (int i = 0; i < profiles.size(); i++) {
                if (link != null && link.equals(profiles.get(i).link)) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0) { showTab(4); return; }
            profiles.remove(idx);
            Store.save(this, profiles);
            if (wasSelected && !profileExists(link)) {
                if (profiles.isEmpty()) {
                    Store.setSelectedLink(this, "");
                } else {
                    Profile repl = profiles.get(
                            Math.min(idx, profiles.size() - 1));
                    Store.setSelectedLink(this, repl.link);
                    toast(repl.name);
                }
            }
            // else: selection link untouched, so it stays selected.
            showTab(4);
        });
        content.addView(confirm);
        LinearLayout cancel = outlineButton("لغو", -1);
        ((LinearLayout.LayoutParams) cancel.getLayoutParams())
                .setMargins(0, dp(6), 0, 0);
        cancel.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
        });
        content.addView(cancel);
        holder[0] = showSheet(content);
    }

    private void importText(String text) {
        if (text == null || text.trim().isEmpty()) return;
        String trimmed = text.trim();
        String lower = trimmed.toLowerCase(Locale.US);
        if (lower.startsWith("http://")) {
            // Subscription links carry server credentials; fetching
            // them over cleartext http would expose/replace them in
            // transit. Reject and ask for the https link instead
            // (the manifest also sets usesCleartextTraffic=false).
            toast("لینک اشتراک باید HTTPS باشد؛ لینک http ناامن پذیرفته نمی‌شود");
            return;
        }
        if (lower.startsWith("https://")) {
            toast("در حال گرفتن لینک اشتراک…");
            new Thread(() -> {
                try {
                    String body = fetch(trimmed);
                    String decoded = body;
                    if (!body.contains("://")) {
                        try {
                            // Compat is API-24-safe (issue 4); normalize
                            // standard base64 to url-safe + padding.
                            String b64 = body.trim()
                                    .replace('+', '-').replace('/', '_')
                                    .replaceAll("\\s", "");
                            while (b64.length() % 4 != 0) b64 += "=";
                            decoded = new String(Compat.b64UrlDecode(b64),
                                    StandardCharsets.UTF_8);
                        } catch (Exception ignored) {
                        }
                    }
                    final String links = decoded;
                    runOnUiThread(() -> addLinks(links));
                } catch (Exception e) {
                    runOnUiThread(() -> toast(I18n.t("گرفتن اشتراک ناموفق: ") + e.getMessage()));
                }
            }, "sub-fetch").start();
        } else {
            addLinks(trimmed);
        }
    }

    /** Import decoded QR content: links, subscription URL, or error. */
    private void importQr(String text) {
        QrContent content = QrContent.parse(text);
        switch (content.kind) {
            case SUBSCRIPTION:
                toast("لینک اشتراک از QR خوانده شد؛ در حال گرفتن کانفیگ‌ها…");
                importText(content.subscriptionUrl);
                break;
            case LINKS:
                addLinks(Compat.join("\n", content.links));
                break;
            default:
                toast("این QR کانفیگ معتبر Xray نیست");
                break;
        }
    }

    private void addLinks(String text) {
        int added = 0;
        int updated = 0;
        int duplicates = 0;
        String firstAddedLink = null;
        // Split line-by-line, never on all whitespace: a profile
        // name after '#' may contain spaces ("#My Server 1") and
        // \s+ would truncate the link at the first space. As a
        // concession to space-separated pastes, a new share-link
        // scheme preceded by whitespace also starts a new entry.
        String normalized = text.replaceAll(
                "(?i)\\s+(?=(?:vless|vmess|trojan|ss|socks)://)", "\n");
        // Dedupe by exact link, against existing profiles and
        // within this batch, so re-importing a subscription does
        // not pile up copies. A known link only refreshes its name.
        Map<String, Profile> byLink = new HashMap<>();
        for (Profile p : profiles) {
            if (p.link != null && !byLink.containsKey(p.link)) {
                byLink.put(p.link, p);
            }
        }
        Set<String> seenInBatch = new HashSet<>();
        for (String line : normalized.split("\\r?\\n")) {
            String link = line.trim();
            if (!LinkParser.isShareLink(link)) continue;
            if (!seenInBatch.add(link)) {
                duplicates++;
                continue;
            }
            try {
                LinkParser.Parsed parsed = LinkParser.parse(link);
                Profile existing = byLink.get(link);
                if (existing != null) {
                    duplicates++;
                    if (parsed.name != null
                            && !parsed.name.equals(existing.name)) {
                        existing.name = parsed.name;
                        updated++;
                    }
                    continue;
                }
                Profile profile = new Profile(parsed.name, link, -1);
                profiles.add(profile);
                byLink.put(link, profile);
                if (firstAddedLink == null) firstAddedLink = link;
                added++;
            } catch (Exception ignored) {
            }
        }
        if (added > 0 || updated > 0) {
            Store.save(this, profiles);
            if (firstAddedLink != null) {
                Store.setSelectedLink(this, firstAddedLink);
            }
            if (added > 0) {
                toast(faNum(added) + I18n.t(" کانفیگ اضافه و انتخاب شد"));
            } else {
                toast(faNum(updated) + I18n.t(" کانفیگ به‌روزرسانی شد"));
            }
            if (tab == 4) showTab(4);
        } else if (duplicates > 0) {
            toast("این کانفیگ‌ها قبلاً اضافه شده‌اند");
            if (tab == 4) showTab(4);
        } else {
            toast("کانفیگ معتبری پیدا نشد");
        }
    }

    private String fetch(String urlStr) throws Exception {
        // Defence in depth: only https subscriptions are fetched,
        // whatever the caller passed. (HttpURLConnection also does
        // not follow redirects across protocols, so an https link
        // cannot silently downgrade to http.)
        if (!urlStr.trim().toLowerCase(Locale.US).startsWith("https://")) {
            throw new Exception(I18n.t(
                    "لینک اشتراک باید HTTPS باشد؛ لینک http ناامن پذیرفته نمی‌شود"));
        }
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setRequestProperty("User-Agent", "HexProVPN/" + appVersionName());
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append('\n');
        }
        return sb.toString();
    }

    // ---- ping tests on a snapshot, applied by link (issues 3/13) ----

    /** Immutable copy of a profile taken before a ping loop. */
    private static final class PingSnap {
        final String id;   // link + link, stable identity
        final String link;
        final String name;
        PingSnap(Profile p) {
            this.link = p.link;
            this.id = p.link + p.link;
            this.name = p.name;
        }
    }

    private List<PingSnap> snapshotProfiles() {
        List<PingSnap> snap = new ArrayList<>();
        for (Profile p : profiles) snap.add(new PingSnap(p));
        return snap;
    }

    private long measurePing(String link) {
        try {
            LinkParser.Parsed parsed = LinkParser.parse(link);
            long delay = Libv2ray.measureOutboundDelay(
                    ConfigBuilder.buildDelayConfig(parsed.outbound),
                    "https://www.gstatic.com/generate_204");
            return delay > 0 ? delay : -2;
        } catch (Throwable t) {
            return -2;
        }
    }

    /**
     * UI thread only: apply a result to the current profile(s) with
     * this link and update only their row(s). Deleted/edited
     * profiles (link gone) are skipped; no index is ever trusted.
     */
    private boolean applyPingResult(String link, long delay) {
        boolean found = false;
        for (Profile p : profiles) {
            if (link != null && link.equals(p.link)) {
                p.ping = delay;
                found = true;
            }
        }
        if (!found) return false;
        List<TextView> rows = profilePingViews.get(link);
        if (rows != null) {
            for (TextView row : rows) row.setText(pingText(delay));
        }
        return true;
    }

    private void pingAllProfiles() {
        if (profiles.isEmpty()) {
            toast("پروفایلی نیست");
            return;
        }
        if (pingRunning) {
            toast("در حال تست…");
            return;
        }
        pingRunning = true;
        toast("تست پینگ شروع شد…");
        // Snapshot copy before the loop (issue 3): the background
        // thread never touches the live list.
        final List<PingSnap> snap = snapshotProfiles();
        new Thread(() -> {
            App.initCore(this);
            for (PingSnap sp : snap) {
                final long delay = measurePing(sp.link);
                // Only the changed row updates; no showTab rebuild,
                // so scroll position is preserved (issue 13).
                runOnUiThread(() -> applyPingResult(sp.link, delay));
            }
            runOnUiThread(() -> {
                pingRunning = false;
                Store.save(this, profiles); // one batched save
                toast("تست پینگ تمام شد");
            });
        }, "ping-all").start();
    }

    // ---------- log / diagnostics tab ----------

    private TextView logTv;
    private TextView diagTv;
    private TextView diagStatusTv;
    private LinearLayout diagBtn;
    private TextView diagBtnLabel;
    private String diagReport = "";
    private boolean diagRunning = false;

    private View logTab() {
        LinearLayout page = new LinearLayout(this);
        UiViews.ArtView shield = new UiViews.ArtView(this, 3);
        shield.setLayoutParams(new LinearLayout.LayoutParams(dp(84), dp(84)));
        page.addView(pageHeader("لاگ و عیب‌یابی",
                "بررسی اتصال و گزارش رویدادها", shield));

        LinearLayout diag = new LinearLayout(this);
        diag.setOrientation(LinearLayout.VERTICAL);
        diag.setLayoutDirection(dir());
        GradientDrawable diagBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#3D2A75"), Color.parseColor("#1B1E33")});
        diagBg.setCornerRadius(dp(26));
        diagBg.setStroke(Math.max(1, dp(1)), BORDER);
        diag.setBackground(diagBg);
        diag.setPadding(dp(18), dp(16), dp(18), dp(14));
        LinearLayout.LayoutParams diagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        diagLp.setMargins(dp(16), dp(6), dp(16), dp(6));
        diag.setLayoutParams(diagLp);
        diag.addView(tv("تشخیص خودکار", 17, TXT, true));
        diagStatusTv = tv(diagRunning ? "در حال اجرای آزمایش…"
                : diagReport.isEmpty() ? "هنوز آزمایشی اجرا نشده است."
                : "آزمایش انجام شد؛ گزارش پایین آمده است.", 12, MUTED, false);
        diagStatusTv.setPadding(0, dp(3), 0, dp(12));
        diag.addView(diagStatusTv);
        LinearLayout tiles = row();
        tiles.setGravity(Gravity.TOP);
        String[][] tileDefs = {
                {String.valueOf(IconView.ENGINE), "هسته"},
                {String.valueOf(IconView.GLOBE), "DNS"},
                {String.valueOf(IconView.BRACES), "API"},
                {String.valueOf(IconView.SCAN), "Endpoint"},
        };
        for (int i = 0; i < tileDefs.length; i++) {
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setLayoutDirection(dir());
            tile.setGravity(Gravity.CENTER);
            GradientDrawable tileBg = new GradientDrawable();
            tileBg.setColor(Color.parseColor("#17102E"));
            tileBg.setCornerRadius(dp(18));
            tile.setBackground(tileBg);
            tile.setPadding(dp(4), dp(13), dp(4), dp(11));
            IconView tiv = new IconView(this,
                    Integer.parseInt(tileDefs[i][0]), VIOLET);
            tile.addView(tiv, new LinearLayout.LayoutParams(dp(24), dp(24)));
            TextView tileLabel = tv(tileDefs[i][1], 12, TXT, false);
            tileLabel.setGravity(Gravity.CENTER);
            tileLabel.setPadding(0, dp(6), 0, 0);
            tile.addView(tileLabel);
            LinearLayout.LayoutParams tileLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) tileLp.setMargins(0, 0, dp(9), 0);
            tiles.addView(tile, tileLp);
        }
        diag.addView(tiles);
        diagBtn = primaryButton(diagRunning ? "در حال عیب‌یابی…" : "شروع عیب‌یابی",
                IconView.HEART_SCAN);
        diagBtnLabel = (TextView) diagBtn.getChildAt(0);
        ((LinearLayout.LayoutParams) diagBtn.getLayoutParams())
                .setMargins(0, dp(14), 0, dp(4));
        diagBtn.setOnClickListener(v -> {
            if (!diagRunning) runDiagnostics();
        });
        diag.addView(diagBtn);
        LinearLayout diagCopy = row();
        diagCopy.setGravity(Gravity.CENTER);
        diagCopy.setPadding(0, dp(9), 0, dp(3));
        TextView diagCopyLabel = tv("کپی گزارش تشخیصی", 13,
                diagReport.isEmpty() ? FAINT : MUTED, false);
        diagCopy.addView(diagCopyLabel);
        IconView diagCopyIcon = new IconView(this, IconView.COPY,
                diagReport.isEmpty() ? FAINT : MUTED);
        LinearLayout.LayoutParams dcLp = new LinearLayout.LayoutParams(dp(17), dp(17));
        dcLp.setMargins(0, 0, dp(7), 0);
        diagCopy.addView(diagCopyIcon, dcLp);
        diagCopy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && !diagReport.isEmpty()) {
                cm.setPrimaryClip(ClipData.newPlainText("HexProVPN diagnostics",
                        diagReport));
                toast("گزارش تشخیص کپی شد");
            } else {
                toast("اول تشخیص خودکار را اجرا کن");
            }
        });
        diag.addView(diagCopy);
        page.addView(diag);

        if (!diagReport.isEmpty() || diagRunning) {
            LinearLayout diagCard = card();
            diagTv = tv(diagReport.isEmpty() ? "…" : diagReport, 11,
                    Color.parseColor("#D9D2F2"), false);
            diagTv.setTypeface(Typeface.MONOSPACE);
            diagCard.addView(diagTv);
            page.addView(diagCard);
        } else {
            diagTv = null;
        }

        LinearLayout eventsHead = row();
        eventsHead.setPadding(dp(20), dp(14), dp(20), dp(4));
        eventsHead.addView(tv("رویدادهای اتصال", 15, TXT, true));
        View esp = new View(this);
        eventsHead.addView(esp, new LinearLayout.LayoutParams(0, 1, 1f));
        LinearLayout refreshRow = row();
        TextView refreshLabel = tv("به‌روزرسانی", 12, VIOLET, false);
        refreshRow.addView(refreshLabel);
        IconView refreshIcon = new IconView(this, IconView.REFRESH, VIOLET);
        LinearLayout.LayoutParams rfLp = new LinearLayout.LayoutParams(dp(16), dp(16));
        rfLp.setMargins(0, 0, dp(6), 0);
        refreshRow.addView(refreshIcon, rfLp);
        refreshRow.setOnClickListener(v -> refreshLog());
        eventsHead.addView(refreshRow);
        page.addView(eventsHead);

        LinearLayout logCard = card();
        logCard.setPadding(dp(18), dp(16), dp(18), dp(6));
        String log = VpnEngineService.fullLog();
        if (log.isEmpty()) {
            logTv = null;
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setLayoutDirection(dir());
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            empty.setPadding(0, dp(14), 0, dp(16));
            IconView listIcon = new IconView(this, IconView.LIST, FAINT);
            LinearLayout.LayoutParams liLp = new LinearLayout.LayoutParams(dp(44), dp(44));
            liLp.gravity = Gravity.CENTER_HORIZONTAL;
            empty.addView(listIcon, liLp);
            TextView emptyTitle = tv("هنوز رویدادی ثبت نشده", 15, TXT, true);
            emptyTitle.setGravity(Gravity.CENTER);
            emptyTitle.setPadding(0, dp(10), 0, 0);
            empty.addView(emptyTitle);
            TextView emptySub = tv("برای دیدن گزارش، یک بار اتصال را امتحان کن.",
                    12, MUTED, false);
            emptySub.setGravity(Gravity.CENTER);
            emptySub.setPadding(0, dp(5), 0, 0);
            empty.addView(emptySub);
            logCard.addView(empty);
        } else {
            logTv = tv(log, 11, Color.parseColor("#D9D2F2"), false);
            logTv.setTextDirection(View.TEXT_DIRECTION_LTR);
            logTv.setTypeface(Typeface.MONOSPACE);
            logCard.addView(logTv);
        }
        logCard.addView(divider());
        LinearLayout logActions = row();
        LinearLayout copyAction = row();
        copyAction.setGravity(Gravity.CENTER);
        copyAction.setPadding(0, dp(6), 0, dp(12));
        copyAction.addView(tv("کپی لاگ", 13, MUTED, false));
        IconView copyIcon = new IconView(this, IconView.COPY, MUTED);
        LinearLayout.LayoutParams ciLp = new LinearLayout.LayoutParams(dp(17), dp(17));
        ciLp.setMargins(0, 0, dp(7), 0);
        copyAction.addView(copyIcon, ciLp);
        copyAction.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("HexProVPN log",
                        VpnEngineService.fullLog()));
                toast("لاگ کپی شد");
            }
        });
        logActions.addView(copyAction, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View laDiv = new View(this);
        laDiv.setBackgroundColor(Color.parseColor("#2A2050"));
        logActions.addView(laDiv, new LinearLayout.LayoutParams(
                Math.max(1, dp(1)), dp(26)));
        LinearLayout shareAction = row();
        shareAction.setGravity(Gravity.CENTER);
        shareAction.setPadding(0, dp(6), 0, dp(12));
        shareAction.addView(tv("اشتراک‌گذاری", 13, MUTED, false));
        IconView shareIcon = new IconView(this, IconView.SHARE, MUTED);
        LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(dp(17), dp(17));
        siLp.setMargins(0, 0, dp(7), 0);
        shareAction.addView(shareIcon, siLp);
        shareAction.setOnClickListener(v -> {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, "Hex Pro VPN log");
            send.putExtra(Intent.EXTRA_TEXT, (diagReport.isEmpty() ? "" : diagReport + "\n")
                    + VpnEngineService.fullLog());
            startActivity(Intent.createChooser(send, I18n.t("اشتراک‌گذاری لاگ")));
        });
        logActions.addView(shareAction, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        logCard.addView(logActions);
        page.addView(logCard);

        LinearLayout note = row();
        note.setGravity(Gravity.CENTER);
        note.setPadding(dp(16), dp(12), dp(16), dp(2));
        IconView lock = new IconView(this, IconView.LOCK, VIOLET);
        note.addView(lock, new LinearLayout.LayoutParams(dp(16), dp(16)));
        TextView noteTv = tv("کلید خصوصی و اطلاعات ورود در لاگ پنهان می‌شوند.",
                12, MUTED, false);
        noteTv.setPadding(0, 0, dp(7), 0);
        note.addView(noteTv);
        page.addView(note);
        return scroll(page);
    }

    private void runDiagnostics() {
        diagRunning = true;
        if (diagBtnLabel != null) diagBtnLabel.setText(I18n.t("در حال عیب‌یابی…"));
        if (diagStatusTv != null) diagStatusTv.setText(I18n.t("در حال اجرای آزمایش…"));
        new Thread(() -> {
            String report = Diagnostics.run(this, soFar ->
                    runOnUiThread(() -> {
                        if (diagTv != null) diagTv.setText(soFar);
                    }));
            diagReport = report;
            diagRunning = false;
            VpnEngineService.logEvent(I18n.t("تشخیص خودکار انجام شد"));
            runOnUiThread(() -> {
                if (tab == 5) showTab(5);
                toast("تشخیص تمام شد؛ گزارش را می‌توانی کپی و بفرستی");
            });
        }, "diagnostics").start();
    }

    private void refreshLog() {
        if (logTv == null) return;
        String log = VpnEngineService.fullLog();
        if (!log.isEmpty()) logTv.setText(log);
    }

    // ---------- connect actions ----------

    private void onPower() {
        if (VpnEngineService.running || VpnEngineService.connecting) {
            Intent stop = new Intent(this, VpnEngineService.class);
            stop.setAction(VpnEngineService.ACTION_STOP);
            startService(stop);
        } else {
            // Power with the editor open confirms the draft first, so
            // what is selected on screen is what connects.
            if (tab == 0 && homeEditorOpen()) {
                if (!saveEngineDraft()) {
                    toast("موتور دلخواهت را انتخاب کن");
                    return;
                }
                rebuildHome();
            }
            startConnect(engine(), false, false);
        }
    }

    private void lowestPing() {
        // Fresh endpoint scan for WARP modes; for Xray pick the best profile.
        if ("xray".equals(engine()) && !profiles.isEmpty()) {
            if (pingRunning) {
                toast("در حال تست…");
                return;
            }
            pingRunning = true;
            toast("تست پینگ پروفایل‌ها و انتخاب بهترین…");
            // Snapshot before the loop; min-ping tracked by link,
            // never by index (issue 3).
            final List<PingSnap> snap = snapshotProfiles();
            new Thread(() -> {
                App.initCore(this);
                String bestLink = null;
                long bestPing = Long.MAX_VALUE;
                for (PingSnap sp : snap) {
                    long delay = measurePing(sp.link);
                    if (delay > 0 && delay < bestPing) {
                        bestPing = delay;
                        bestLink = sp.link;
                    }
                    final long d = delay;
                    runOnUiThread(() -> applyPingResult(sp.link, d));
                }
                final String chosenLink = bestLink;
                runOnUiThread(() -> {
                    pingRunning = false;
                    Store.save(this, profiles); // one batched save
                    // Skip a best profile deleted/edited meanwhile.
                    if (chosenLink != null && profileExists(chosenLink)) {
                        Store.setSelectedLink(this, chosenLink);
                        toast("بهترین پروفایل انتخاب شد؛ در حال اتصال…");
                        startConnect("xray", false, false);
                    } else {
                        toast("هیچ پروفایلی پاسخ نداد");
                    }
                });
            }, "lowest-ping").start();
        } else {
            startConnect("auto".equals(engine()) ? "auto" : engine(), true, false);
        }
    }

    private void startConnect(String engineKey, boolean rescan, boolean newKey) {
        startConnect(engineKey, rescan, newKey, null);
    }

    private void startConnect(String engineKey, boolean rescan, boolean newKey,
                              String scanOverride) {
        pendingEngine = engineKey;
        pendingRescan = rescan;
        pendingNewKey = newKey;
        pendingScanOverride = scanOverride;
        Intent prepare = VpnService.prepare(this);
        if (prepare != null) {
            startActivityForResult(prepare, REQ_VPN);
        } else {
            launchService();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FIREFOX) {
            refreshFirefoxPanel();
        } else if (requestCode == REQ_QR && resultCode == RESULT_OK && data != null) {
            importQr(data.getStringExtra(QrScanActivity.EXTRA_QR_TEXT));
        } else if (requestCode == REQ_VPN && resultCode == RESULT_OK) {
            launchService();
        } else if (requestCode == REQ_VPN) {
            pendingScanOverride = null;
            toast("اجازه‌ی VPN داده نشد");
        }
    }

    private void launchService() {
        Intent i = new Intent(this, VpnEngineService.class);
        i.setAction(VpnEngineService.ACTION_START);
        i.putExtra(VpnEngineService.EXTRA_ENGINE, pendingEngine);
        i.putExtra(VpnEngineService.EXTRA_SCAN,
                pendingScanOverride != null ? pendingScanOverride : scanMode());
        pendingScanOverride = null; // one-shot; saved mode untouched
        i.putExtra(VpnEngineService.EXTRA_RESCAN, pendingRescan);
        i.putExtra(VpnEngineService.EXTRA_NEW_KEY, pendingNewKey);
        i.putExtra(VpnEngineService.EXTRA_PSIPHON_REGION,
                prefs().getString("psiphon_region", ""));
        Profile sel = selectedProfile();
        if (sel != null) {
            i.putExtra(VpnEngineService.EXTRA_PROFILE_LINK, sel.link);
            i.putExtra(VpnEngineService.EXTRA_PROFILE_NAME, sel.name);
        }
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            startForegroundService(i);
        } else {
            startService(i);
        }
        showTab(0);
    }

    // ---------- formatting helpers ----------

    private String bytes(long b) {
        if (b < 1024) return faNum(b) + " B";
        if (b < 1024 * 1024) return faNum(Math.round(b / 102.4) / 10.0) + " KB";
        if (b < 1024L * 1024 * 1024) return faNum(Math.round(b / 104857.6) / 10.0) + " MB";
        return faNum(Math.round(b / 107374182.4) / 10.0) + " GB";
    }

    private String faClock(long sec) {
        long h = sec / 3600, m = (sec % 3600) / 60, s = sec % 60;
        return faNum(String.format(Locale.US, "%02d:%02d:%02d", h, m, s));
    }

    private String appVersionName() {
        try {
            String v = getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
            return v == null ? "" : v;
        } catch (Exception e) {
            return "";
        }
    }

    static String faNum(Object v) {
        String s = String.valueOf(v);
        if (I18n.EN) return s;
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c >= '0' && c <= '9') sb.append((char) ('۰' + (c - '0')));
            else if (c == '.') sb.append('٫');
            else sb.append(c);
        }
        return sb.toString();
    }

    // ---------- custom views ----------

    /** Deep-violet page backdrop with a soft violet glow up top. */
    static class BgView extends View {
        BgView(Context ctx) { super(ctx); }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth(), h = getHeight();
            Paint bgPaint = new Paint();
            bgPaint.setShader(new LinearGradient(0, 0, 0, h,
                    Color.parseColor("#150C2B"), BG, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, bgPaint);
            Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
            float cx = w / 2f, cy = h * 0.10f, r = w * 0.85f;
            glow.setShader(new RadialGradient(cx, cy, r,
                    Color.parseColor("#2E8B5CF6"), Color.TRANSPARENT,
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, r, glow);
        }
    }

    /** Thin connecting progress bar (RTL fill from the right). */
    static class StageBar extends View {
        private float frac = 0.15f;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        StageBar(Context ctx) { super(ctx); }

        void setFrac(float f) {
            frac = Math.max(0.04f, Math.min(1f, f));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.parseColor("#2A2050"));
            canvas.drawRoundRect(0, 0, w, h, h / 2f, h / 2f, paint);
            paint.setShader(new LinearGradient(w * (1 - frac), 0, w, 0,
                    BLUE, Color.parseColor("#BFE3FF"), Shader.TileMode.CLAMP));
            canvas.drawRoundRect(w * (1 - frac), 0, w, h, h / 2f, h / 2f, paint);
            paint.setShader(null);
        }
    }

    static class SparkView extends View {
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int color;
        private List<Float> data = new ArrayList<>();

        SparkView(Context ctx, int color) {
            super(ctx);
            this.color = color;
            line.setColor(color);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(2.4f);
            line.setStrokeCap(Paint.Cap.ROUND);
            fill.setStyle(Paint.Style.FILL);
        }

        void setData(List<Float> d) {
            data = new ArrayList<>(d);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            if (data.size() < 2) {
                // flat baseline with end dot, like the reference at 0
                line.setAlpha(160);
                canvas.drawLine(0, h - 5f, w, h - 5f, line);
                line.setAlpha(255);
                Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
                dot.setColor(color);
                canvas.drawCircle(w - 4f, h - 5f, 4f, dot);
                return;
            }
            float max = 1f;
            for (float v : data) max = Math.max(max, v);
            float[] xs = new float[data.size()];
            float[] ys = new float[data.size()];
            for (int i = 0; i < data.size(); i++) {
                xs[i] = w * i / (data.size() - 1f);
                ys[i] = h - 5f - (h - 12f) * (data.get(i) / max);
            }
            Path p = new Path();
            p.moveTo(xs[0], ys[0]);
            for (int i = 1; i < xs.length; i++) {
                float mx = (xs[i - 1] + xs[i]) / 2f;
                p.cubicTo(mx, ys[i - 1], mx, ys[i], xs[i], ys[i]);
            }
            Path area = new Path(p);
            area.lineTo(w, h);
            area.lineTo(0, h);
            area.close();
            fill.setShader(new LinearGradient(0, 0, 0, h,
                    Color.argb(70, Color.red(color), Color.green(color),
                            Color.blue(color)),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP));
            canvas.drawPath(area, fill);
            fill.setShader(null);
            canvas.drawPath(p, line);
            Paint endDot = new Paint(Paint.ANTI_ALIAS_FLAG);
            endDot.setColor(color);
            canvas.drawCircle(xs[xs.length - 1], ys[ys.length - 1], 4f, endDot);
        }
    }
}
