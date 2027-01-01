package ir.hamid.xrayvpn;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.res.ColorStateList;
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
import android.net.Uri;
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
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import libv2ray.Libv2ray;

/**
 * Hex Pro VPN 6.0 — complete theme redesign to the owner's light
 * navy reference (style/ideas only, own implementation): soft
 * gray-blue background, white cards, deep navy primary, connecting
 * timer on top, download/upload cards, circular power button with
 * a thick navy ring (blue connecting, teal connected), server /
 * profile rows with flags, thick-arc speed gauge, history bar
 * chart, minimal bottom nav. Dark/AMOLED navy variants kept.
 * Persian RTL default + English. All engines/flows preserved;
 * presentation only.
 */
public class MainActivity extends Activity {

    private static final int REQ_VPN = 10;
    private static final int REQ_QR = 11;
    private static final int REQ_FIREFOX = 12;
    private static final int REQ_NOTIFICATIONS = 13;
    private static final int REQ_BACKUP_EXPORT = 14;
    private static final int REQ_BACKUP_IMPORT = 15;
    static final String COPYRIGHT = "© Hamid Qashqaei";

    // v6.0 navy design system; values come from the Theme palette
    // (light default / dark / AMOLED), refreshed in onCreate
    // before any view is built. Not final: recreate() after the
    // settings toggle re-reads them for the new theme.
    private static int BG = Theme.bg();
    private static int CARD = Theme.card();
    private static int CARD2 = Theme.card2();
    private static int BORDER = Theme.border();
    private static int VIOLET = Theme.violet();
    private static int VIOLET_DEEP = Theme.violetDeep();
    private static int TEAL = Theme.teal();
    private static int BLUE = Theme.blue();
    private static int TXT = Theme.txt();
    private static int MUTED = Theme.muted();
    private static int FAINT = Theme.faint();

    private static void refreshPalette() {
        BG = Theme.bg();
        CARD = Theme.card();
        CARD2 = Theme.card2();
        BORDER = Theme.border();
        VIOLET = Theme.violet();
        VIOLET_DEEP = Theme.violetDeep();
        TEAL = Theme.teal();
        BLUE = Theme.blue();
        TXT = Theme.txt();
        MUTED = Theme.muted();
        FAINT = Theme.faint();
    }

    private FrameLayout content;
    private LinearLayout navBar;
    private int tab = 0;
    private boolean advancedOpen = false;
    private boolean regionOpen = false;
    private boolean protocolOpen = false; // v4.9 Psiphon protocol list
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
            timerTv, summarySubTv,
            summaryCurrentTv,
            countryTv, ipTv, pingTv, engineTv, bannerSubTv;
    private IconView pillIcon, bannerIcon;
    private LinearLayout pillBox, bannerBox, stageCard, errorCard,
            firstRunCard;
    private TextView stageTitleTv, stageSecTv, errorMetaTv, errorLogTv;
    // v4.9 exit-IP row (home sheet) + hide-IP eye.
    private LinearLayout exitRow;
    private TextView exitTextTv;
    private IconView eyeIcon;
    // v5.0 live uplink/downlink row (home sheet, while connected).
    private LinearLayout speedRow;
    private TextView downRateTv, upRateTv;
    private long lastSubsUpdatedSeen = 0;
    private boolean subsRefreshingUi = false;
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
    // v4.5: parallel ping (pool of 6) with cancellation. The
    // generation counter invalidates in-flight results after a
    // cancel (Libv2ray.measureOutboundDelay cannot be interrupted,
    // so queued probes are dropped and late results discarded).
    private ExecutorService pingPool;
    private final AtomicBoolean pingCancelled = new AtomicBoolean(false);
    private final AtomicInteger pingGeneration = new AtomicInteger(0);
    private TextView pingLabelTv;
    private LinearLayout pingCancelRow;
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
    // v4.4: user asked for Mozilla sign-in while no engine was up;
    // after the one-tap smart connect lands, open sign-in (which
    // then routes through that engine, past Mozilla's region gate).
    private boolean pendingFirefoxLogin = false;
    private long pendingFirefoxLoginSince = 0;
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
        String e = prefs().getString("engine", "auto");
        // v4.6: standalone Aether removed from the UI; a stored
        // 'aether' selection falls back to smart choice here
        // (the service maps it the same way).
        return "aether".equals(e) ? "auto" : e;
    }

    private String scanMode() {
        return prefs().getString("scan", "balanced");
    }

    // ---- v4.9 preferences (Psiphon protocol/workers, hide IP,
    // stealth launcher) — all in hamid_vpn_pro like engine/scan.
    private String psiphonProtocol() {
        return PsiphonConfig.normalizePref(
                prefs().getString("psiphon_protocol", "auto"));
    }

    private int psiphonWorkers() {
        return PsiphonConfig.normalizeWorkers(
                prefs().getInt("psiphon_workers", 0));
    }

    private boolean hideIp() {
        return prefs().getBoolean("hide_ip", false);
    }

    private boolean stealthOn() {
        return prefs().getBoolean("stealth", false);
    }

    /** Swap the launcher alias (icon+name). DONT_KILL_APP keeps
     *  the running process/tunnel; the launcher may take a few
     *  seconds to redraw the icon. */
    private void setStealth(boolean on) {
        prefs().edit().putBoolean("stealth", on).apply();
        PackageManager pm = getPackageManager();
        pm.setComponentEnabledSetting(
                new ComponentName(this, "ir.hamid.xrayvpn.LauncherStealth"),
                on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP);
        pm.setComponentEnabledSetting(
                new ComponentName(this, "ir.hamid.xrayvpn.LauncherDefault"),
                on ? PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP);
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
        I18n.EN = "en".equals(Store.language(this));
        Theme.init(this);
        refreshPalette();
        Locale loc = new Locale(I18n.EN ? "en" : "fa");
        Locale.setDefault(loc);
        android.content.res.Configuration cfg =
                new android.content.res.Configuration(getResources().getConfiguration());
        cfg.setLocale(loc);
        cfg.setLayoutDirection(loc);
        getResources().updateConfiguration(cfg, getResources().getDisplayMetrics());
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        if (Theme.light) {
            // Dark status/nav icons on the light background.
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                            | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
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
        // v5.0: background sub auto-update may have rewritten
        // profiles while we were away.
        profiles = Store.load(this);
        lastSubsUpdatedSeen = Store.subsUpdatedAt(this);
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
                new int[]{Theme.btnStart(), Theme.btnEnd()});
        g.setCornerRadius(dp(16));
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
        c.setBackground(roundedBg(CARD, 18, BORDER));
        c.setElevation(dp(2));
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
        d.setBackgroundColor(Theme.divider());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        lp.setMargins(0, dp(12), 0, dp(12));
        d.setLayoutParams(lp);
        return d;
    }

    /** Big navy primary button with optional icon. */
    private LinearLayout primaryButton(String text, int icon) {
        LinearLayout b = row();
        b.setGravity(Gravity.CENTER);
        b.setContentDescription(I18n.t(text));
        b.setBackground(gradientBtnBg());
        b.setPadding(dp(16), dp(16), dp(16), dp(16));
        b.setElevation(dp(3));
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
        b.setContentDescription(I18n.t(text));
        b.setBackground(roundedBg(CARD, 16, BORDER));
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
        pill.setContentDescription(text);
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
        texts.addView(tv(title, 24, TXT, true));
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
        return circleBtn(icon, color, null);
    }

    /** Icon-only button; desc is its accessibility label (v4.5). */
    private FrameLayout circleBtn(int icon, int color, String desc) {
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
        if (desc != null) b.setContentDescription(I18n.t(desc));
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
        nav.setBackground(roundedBg(Theme.navBg(), 24, BORDER));
        nav.setPadding(dp(6), dp(6), dp(6), dp(6));
        nav.setElevation(dp(6));
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setLayoutDirection(dir());
            item.setGravity(Gravity.CENTER);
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
            item.setContentDescription(I18n.t(labels[i]));
            item.setTag(new Object[]{icon, label, icons[i], null, targets[i],
                    labels[i]});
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
            navBar.getChildAt(i).setContentDescription(I18n.t((String) pair[5])
                    + (sel ? I18n.t(" (انتخاب‌شده)") : ""));
            navBar.getChildAt(i).setSelected(sel);
            if (sel) {
                GradientDrawable selBg = new GradientDrawable();
                selBg.setColor(Theme.selected());
                selBg.setCornerRadius(dp(18));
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
        // tall (spacer pushes notices to the bottom) and grows /
        // scrolls when the expanded editor is taller.
        homeScroll.addView(column, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(homeScroll, match());

        // Brand row (start-aligned, LTR wordmark).
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(22), dp(18), dp(22), dp(6));
        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.HORIZONTAL);
        brand.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        brand.addView(new UiViews.BrandLogoView(this), lp(dp(28), dp(28)));
        LinearLayout brandText = new LinearLayout(this);
        brandText.setOrientation(LinearLayout.HORIZONTAL);
        brandText.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        LinearLayout.LayoutParams btLp = lp(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        btLp.setMarginStart(dp(8));
        TextView brandMain = previewTv("Hex Pro ", 19,
                Theme.heroTxt(), true);
        brandMain.setTextDirection(View.TEXT_DIRECTION_LTR);
        brandMain.setLetterSpacing(-0.02f);
        brandText.addView(brandMain);
        brandVpnTv = previewTv("VPN", 19, Theme.heroAccent(), false);
        brandVpnTv.setTextDirection(View.TEXT_DIRECTION_LTR);
        brandText.addView(brandVpnTv);
        brand.addView(brandText, btLp);
        top.addView(brand);
        column.addView(top);

        // Connecting timer, top centre (v6.0 reference): label +
        // big clock, always visible (00:00:00 while idle).
        TextView timerLabel = previewTv("زمان اتصال", 11,
                Theme.heroMuted(), false);
        timerLabel.setGravity(Gravity.CENTER);
        timerLabel.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        LinearLayout.LayoutParams tlLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tlLp.topMargin = dp(8);
        column.addView(timerLabel, tlLp);
        timerTv = previewTv(faClock(0), 30, Theme.heroTxt(), true);
        timerTv.setGravity(Gravity.CENTER);
        timerTv.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        timerTv.setTextDirection(View.TEXT_DIRECTION_LTR);
        LinearLayout.LayoutParams tmLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tmLp.topMargin = dp(2);
        tmLp.bottomMargin = dp(12);
        column.addView(timerTv, tmLp);

        // Server / engine card (white), or the engine editor.
        LinearLayout serverWrap = new LinearLayout(this);
        serverWrap.setOrientation(LinearLayout.VERTICAL);
        serverWrap.setLayoutDirection(dir());
        serverWrap.setPadding(dp(20), 0, dp(20), 0);
        if (editing) {
            LinearLayout editorCard = new LinearLayout(this);
            editorCard.setOrientation(LinearLayout.VERTICAL);
            editorCard.setLayoutDirection(dir());
            editorCard.setBackground(roundedBg(Theme.summaryBg(), 18,
                    Theme.summaryBorder()));
            editorCard.setElevation(dp(2));
            editorCard.setPadding(dp(16), dp(16), dp(16), dp(16));
            editorCard.addView(engineEditor());
            serverWrap.addView(editorCard);
        } else {
            serverWrap.addView(engineSummary());
        }
        column.addView(serverWrap);

        // Download / upload cards, side by side (live rates while
        // connected, honest zero while idle).
        LinearLayout speedWrap = new LinearLayout(this);
        speedWrap.setOrientation(LinearLayout.VERTICAL);
        speedWrap.setLayoutDirection(dir());
        speedWrap.setPadding(dp(20), 0, dp(20), 0);
        speedWrap.addView(speedRowView());
        column.addView(speedWrap);

        // Circular power button with thick navy ring + status.
        LinearLayout heroCol = new LinearLayout(this);
        heroCol.setOrientation(LinearLayout.VERTICAL);
        heroCol.setLayoutDirection(dir());
        heroCol.setGravity(Gravity.CENTER_HORIZONTAL);
        heroCol.setPadding(dp(15), dp(20), dp(15), dp(8));
        powerView = new UiViews.PreviewPowerView(this);
        LinearLayout.LayoutParams pLp = lp(dp(196), dp(196));
        pLp.gravity = Gravity.CENTER_HORIZONTAL;
        powerView.setLayoutParams(pLp);
        powerView.setContentDescription(I18n.t("دکمه‌ی اتصال؛ آماده برای اتصال"));
        powerView.setOnClickListener(v -> {
            v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(110)
                    .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f)
                            .setDuration(180).start()).start();
            onPower();
        });
        heroCol.addView(powerView);
        statusTv = previewTv("آماده برای اتصال", 17,
                Theme.heroTxt(), true);
        statusTv.setGravity(Gravity.CENTER);
        statusTv.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        LinearLayout.LayoutParams stLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(14);
        heroCol.addView(statusTv, stLp);
        subtitleTv = previewTv(heroIdleSubtitle(), 12,
                Theme.heroMuted(), false);
        subtitleTv.setGravity(Gravity.CENTER);
        subtitleTv.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        subtitleTv.setMaxLines(2);
        subtitleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams suLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        suLp.topMargin = dp(6);
        heroCol.addView(subtitleTv, suLp);
        column.addView(heroCol, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // Exit-IP row + stage/error/first-run notices at the bottom.
        View spacer = new View(this);
        column.addView(spacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setLayoutDirection(dir());
        bottom.setPadding(dp(20), 0, dp(20), dp(18));
        bottom.addView(exitRowView());
        bottom.addView(homeNotices());
        column.addView(bottom, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return root;
    }

    /**
     * v4.9 exit row: country + exit IP + data transferred, with a
     * hide-IP eye (shirokhorshid exit-IP-check idea). Only shown
     * while a tunnel is up, so the idle preview home is unchanged.
     */
    private View exitRowView() {
        exitRow = row();
        exitRow.setBackground(roundedBg(Theme.summaryBg(), 18,
                Theme.summaryBorder()));
        exitRow.setElevation(dp(2));
        exitRow.setPadding(dp(16), dp(10), dp(8), dp(10));
        LinearLayout.LayoutParams lp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        exitRow.setLayoutParams(lp);
        exitRow.addView(iconTile(IconView.GLOBE, TEAL, CARD2),
                new LinearLayout.LayoutParams(dp(38), dp(38)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutDirection(dir());
        texts.setPadding(0, 0, dp(12), 0);
        texts.addView(previewTv("IP خروجی", 11, MUTED, false));
        exitTextTv = previewTv("", 13, TXT, true);
        exitTextTv.setTextDirection(View.TEXT_DIRECTION_LTR);
        exitTextTv.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        LinearLayout.LayoutParams etLp = lp(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        etLp.topMargin = dp(3);
        texts.addView(exitTextTv, etLp);
        exitRow.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        FrameLayout eye = new FrameLayout(this);
        eyeIcon = new IconView(this,
                hideIp() ? IconView.EYE_OFF : IconView.EYE, MUTED);
        FrameLayout.LayoutParams eiLp = new FrameLayout.LayoutParams(
                dp(24), dp(24));
        eiLp.gravity = Gravity.CENTER;
        eye.addView(eyeIcon, eiLp);
        eye.setContentDescription(I18n.t(hideIp()
                ? "نمایش IP خروجی" : "مخفی‌کردن IP خروجی"));
        eye.setOnClickListener(v -> {
            prefs().edit().putBoolean("hide_ip", !hideIp()).apply();
            rebuildHome();
        });
        exitRow.addView(eye, new LinearLayout.LayoutParams(dp(48), dp(48)));
        exitRow.setVisibility(View.GONE);
        return exitRow;
    }

    /**
     * v5.0 live uplink/downlink speeds, prominent while connected
     * (owner request). Rates come from the core counters
     * (VpnEngineService upload/downloadBytesPerSec, honest zero
     * until two polls land); totals ride along underneath.
     */
    private View speedRowView() {
        speedRow = row();
        LinearLayout.LayoutParams lp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        speedRow.setLayoutParams(lp);
        LinearLayout downCard = speedCard(true);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dLp.setMarginEnd(dp(6));
        speedRow.addView(downCard, dLp);
        LinearLayout upCard = speedCard(false);
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        uLp.setMarginStart(dp(6));
        speedRow.addView(upCard, uLp);
        return speedRow;
    }

    /** One white download/upload card (v6.0 reference pair). */
    private LinearLayout speedCard(boolean download) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(dir());
        card.setBackground(roundedBg(Theme.summaryBg(), 18,
                Theme.summaryBorder()));
        card.setElevation(dp(2));
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        card.addView(speedCell(download));
        return card;
    }

    private LinearLayout speedCell(boolean download) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setLayoutDirection(dir());
        int color = download ? TEAL : VIOLET;
        LinearLayout labelRow = row();
        labelRow.addView(new IconView(this,
                        download ? IconView.DOWNLOAD : IconView.UPLOAD,
                        color),
                new LinearLayout.LayoutParams(dp(17), dp(17)));
        TextView label = previewTv(download ? "دانلینک" : "آپلینک",
                12, MUTED, false);
        label.setPadding(0, 0, dp(6), 0);
        labelRow.addView(label);
        cell.addView(labelRow);
        TextView val = previewTv("0 B/s", 18, TXT, true);
        val.setTextDirection(View.TEXT_DIRECTION_LTR);
        val.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        LinearLayout.LayoutParams vLp = lp(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        vLp.topMargin = dp(5);
        cell.addView(val, vLp);
        if (download) downRateTv = val; else upRateTv = val;
        return cell;
    }

    /** "1.2 MB/s" style rate text (LTR, Latin digits in en). */
    private String rateText(long bytesPerSec) {
        double v = Math.max(0, bytesPerSec);
        String num, unit;
        if (v < 1024) { num = faNum(Math.round(v)); unit = "B/s"; }
        else if (v < 1024 * 1024) {
            num = faNum(Math.round(v / 102.4) / 10.0); unit = "KB/s";
        } else {
            num = faNum(Math.round(v / 104857.6) / 10.0); unit = "MB/s";
        }
        return num + " " + unit;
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
        stageTitleTv = previewTv("", 12, MUTED, false);
        stageRow.addView(stageTitleTv, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        stageSecTv = previewTv("", 11, FAINT, false);
        stageRow.addView(stageSecTv);
        TextView cancel = previewTv("لغو", 12,
                VIOLET, true);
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
        errorMetaTv = previewTv("", 11, Theme.danger(), false);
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
                + "۲) دکمه‌ی دایره‌ای اتصال را بزن ۳) تمام؛ بهترین مسیر "
                + "خودش انتخاب می‌شود.",
                12, MUTED, false);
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
        summary.setBackground(roundedBg(Theme.summaryBg(), 18,
                Theme.summaryBorder()));
        summary.setElevation(dp(2));
        summary.setPadding(dp(16), dp(13), dp(16), dp(13));
        // Exit-country flag (globe until a tunnel verifies).
        flagView = new UiViews.FlagView(this);
        flagView.setCode(VpnEngineService.exitLoc);
        LinearLayout.LayoutParams fLp = lp(dp(38), dp(38));
        fLp.setMarginEnd(dp(12));
        summary.addView(flagView, fLp);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutDirection(dir());
        summaryCurrentTv = previewTv(engineDisplay(engine()), 15,
                TXT, true);
        texts.addView(summaryCurrentTv);
        summarySubTv = previewTv("موتور اتصال", 11, MUTED, false);
        LinearLayout.LayoutParams sLp = lp(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(3);
        texts.addView(summarySubTv, sLp);
        summary.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView change = previewTv(I18n.t("تغییر موتور"), 13,
                VIOLET, false);
        summary.addView(change);
        IconView chev = new IconView(this, chevFwd(), FAINT);
        LinearLayout.LayoutParams cLp = lp(dp(18), dp(18));
        cLp.setMarginStart(dp(4));
        summary.addView(chev, cLp);
        summary.setContentDescription(I18n.t("تغییر موتور"));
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
        TextView h1 = previewTv("موتور اتصال", 19, TXT, true);
        h1.setLetterSpacing(-0.02f);
        heading.addView(h1, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        heading.addView(previewTv("انتخاب روش اتصال", 11,
                MUTED, false));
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
                    FAINT, false);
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
                new int[]{Theme.btnStart(), Theme.btnEnd()}, 16, 0));
        apply.setElevation(dp(3));
        apply.setAlpha(applyEnabled ? 1f : 0.45f);
        String applyText = draftManual && applyEnabled
                ? I18n.t("تأیید ") + engineDisplay(draftEngine)
                : I18n.t("تأیید انتخاب");
        TextView applyLabel = previewTv(applyText, 14,
                Color.WHITE, true);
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

    /** Smart / manual option card (white, navy when selected). */
    private View engineOption(final boolean manual) {
        boolean selected = draftManual == manual;
        LinearLayout opt = row();
        opt.setPadding(dp(13), dp(15), dp(13), dp(15));
        if (selected) {
            opt.setBackground(roundedBg(Theme.selected(), 18,
                    Theme.violetDeep()));
        } else {
            opt.setBackground(roundedBg(Theme.optionBg(), 18,
                    Theme.optionBorder()));
        }
        LinearLayout.LayoutParams oLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        oLp.bottomMargin = dp(10);
        opt.setLayoutParams(oLp);

        FrameLayout ico = new FrameLayout(this);
        ico.setBackground(roundedBg(selected
                ? Theme.accentSoft() : Theme.optionIconBg(), 14, 0));
        IconView icon = new IconView(this,
                manual ? IconView.SLIDERS2 : IconView.BOLT_OUTLINE,
                selected ? VIOLET : MUTED);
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
                14, TXT, true));
        if (!manual) {
            TextView badge = previewTv("پیشنهادی", 9,
                    VIOLET, false);
            badge.setBackground(roundedBg(Theme.accentSoft(), 6, 0));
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
        TextView descTv = previewTv(desc, 11, MUTED, false);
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

    /** Manual engine group: Psiphon(3) / WARP(2) / Firefox / Xray. */
    private View engineGroup() {
        String[][] groups = {
                {"Psiphon", "P", "psiphon", "psiphon-warp", "warp-psiphon"},
                {"WARP", "W", "masque", "warp"},
                {"Firefox", "F", "firefox"},
                {"Xray", "X", "xray"}};
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setLayoutDirection(dir());
        group.setBackground(roundedBg(Theme.groupBg(), 18,
                Theme.groupBorder()));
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
                sub.setBackgroundColor(Theme.accentSoft());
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
                d.setBackgroundColor(Theme.rowDivider());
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
            r.setBackgroundColor(Theme.selected());
        TextView symbol = previewTv(g[1], 14,
                VIOLET, true);
        symbol.setGravity(Gravity.CENTER);
        symbol.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        symbol.setTextDirection(View.TEXT_DIRECTION_LTR);
        symbol.setBackground(roundedBg(Theme.accentSoft(), 10, 0));
        LinearLayout.LayoutParams sLp = lp(dp(29), dp(29));
        sLp.setMarginEnd(dp(12));
        r.addView(symbol, sLp);
        TextView name = previewTv(g[0], 14,
                active ? VIOLET : TXT, false);
        name.setTextDirection(View.TEXT_DIRECTION_LTR);
        name.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        r.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (hasItems) {
            TextView count = previewTv(g.length - 2 == 3
                    ? "۳ روش" : "۲ روش", 10,
                    FAINT, false);
            LinearLayout.LayoutParams cLp = lp(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.setMarginEnd(dp(8));
            r.addView(count, cLp);
            TextView arrow = previewTv(I18n.EN ? "›" : "‹", 19,
                    FAINT, false);
            arrow.setTextDirection(View.TEXT_DIRECTION_LTR);
            if (open) arrow.setRotation(I18n.EN ? 90f : -90f);
            r.addView(arrow);
        } else if (active) {
            r.addView(previewTv("✓", 16, VIOLET, false));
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
            r.setBackgroundColor(Theme.selected());
        TextView name = previewTv(engineDisplay(key), 12,
                chosen ? VIOLET : TXT, false);
        name.setTextDirection(View.TEXT_DIRECTION_LTR);
        name.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        r.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (chosen)
            r.addView(previewTv("✓", 16, VIOLET, false));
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
            if (pendingFirefoxLogin) {
                // v4.4/v4.6 flow (v4.7 DE route removed in v4.8):
                // one-tap smart connect, then sign-in opens proxied
                // through that engine.
                if (VpnEngineService.running) {
                    pendingFirefoxLogin = false;
                    toast("وصل شد ✅ در حال باز کردن ورود موزیلا از مسیر موتور…");
                    openFirefoxSignIn();
                } else if (System.currentTimeMillis()
                        - pendingFirefoxLoginSince > 180000) {
                    pendingFirefoxLogin = false;
                    toast("اتصال هوشمند کامل نشد؛ دوباره تلاش کن");
                }
            }
            refreshHome();
            handler.removeCallbacks(this);
            // v4.5 lazy refresh: 500ms only while connecting/
            // running or on the log tab; idle home ticks at 2s
            // (clock/status do not change faster than that).
            // v4.9 battery cadence (ScanPlan.tickerDelayMs):
            // 500ms connecting, 1s running/log, 3s idle.
            handler.postDelayed(this, ScanPlan.tickerDelayMs(
                    VpnEngineService.connecting,
                    VpnEngineService.running, tab == 5));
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

    /** Avoids layout churn when the ticker re-sets the same text. */
    private static void setTextIfChanged(TextView tv, String text) {
        if (tv != null && text != null
                && !text.equals(tv.getText().toString())) {
            tv.setText(text);
        }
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
        if (powerView != null) {
            powerView.setState(state, prog);
            powerView.setContentDescription(I18n.t(
                    state == UiViews.STATE_ON
                            ? "دکمه‌ی اتصال؛ متصل است، برای قطع بزن"
                            : state == UiViews.STATE_CONNECTING
                            ? "دکمه‌ی اتصال؛ در حال اتصال، برای لغو بزن"
                            : "دکمه‌ی اتصال؛ آماده برای اتصال"));
        }

        // v3.3 (issue 1): green/protected only after exit verification.
        boolean exitVerified = VpnEngineService.exitVerified;
        boolean exitChecking = VpnEngineService.exitChecking;
        long elapsed = running && VpnEngineService.connectedSince > 0
                ? (System.currentTimeMillis()
                        - VpnEngineService.connectedSince) / 1000 : 0;
        int subColor = Theme.heroMuted();
        // v4.2: always name the protocol/engine that actually
        // connected (auto mode used to hide it). Live: engineKey/
        // engineLabel update on every fallback stage, and this
        // refresh runs every 500ms.
        String proto = activeProtocolLabel();
        if (summaryCurrentTv != null) {
            setTextIfChanged(summaryCurrentTv, (running || connecting) && !proto.isEmpty()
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
                            : " · " + NetUtil.displayIp(
                                    VpnEngineService.exitIp, hideIp())));
            subColor = Theme.heroTeal();
        } else if (running) {
            statusTv.setText(I18n.t(exitChecking
                    ? "تونل برقرار است؛ بررسی خروجی…"
                    : "تونل برقرار است؛ خروجی تأیید نشده"));
            subtitleTv.setText((proto.isEmpty() ? "" : proto + " · ")
                    + faClock(elapsed) + " · " + I18n.t(exitChecking
                    ? "در حال بررسی خروجی…" : "خروجی هنوز تأیید نشده است"));
            subColor = Theme.heroBlue();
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
        statusTv.setTextSize(17);
        // Top timer: connected duration, or connecting elapsed.
        long timerSec = running ? elapsed
                : connecting && VpnEngineService.scanStartedAt > 0
                        ? (System.currentTimeMillis()
                                - VpnEngineService.scanStartedAt) / 1000
                        : 0;
        setTextIfChanged(timerTv, faClock(Math.max(0, timerSec)));
        if (flagView != null) flagView.setCode(
                running ? VpnEngineService.exitLoc : "");
        if (summarySubTv != null) {
            setTextIfChanged(summarySubTv, running
                    && !VpnEngineService.exitLoc.isEmpty()
                    ? NetUtil.countryFa(VpnEngineService.exitLoc)
                    : I18n.t("موتور اتصال"));
        }

        // v5.0: a background subscription auto-update (after a
        // successful connection) rewrites Store profiles; pick
        // them up so Xray selection/list never go stale.
        long subsAt = Store.subsUpdatedAt(this);
        if (subsAt != lastSubsUpdatedSeen) {
            lastSubsUpdatedSeen = subsAt;
            profiles = Store.load(this);
        }
        if (speedRow != null) {
            // Cards stay visible (reference layout); rates are an
            // honest zero while no tunnel is up.
            setTextIfChanged(downRateTv, rateText(running
                    ? VpnEngineService.downloadBytesPerSec() : 0));
            setTextIfChanged(upRateTv, rateText(running
                    ? VpnEngineService.uploadBytesPerSec() : 0));
        }
        if (exitRow != null) {
            exitRow.setVisibility(running ? View.VISIBLE : View.GONE);
            if (running && exitTextTv != null) {
                String ip = VpnEngineService.exitIp.isEmpty()
                        ? I18n.t("در حال بررسی…")
                        : NetUtil.displayIp(VpnEngineService.exitIp, hideIp());
                String country = VpnEngineService.exitLoc.isEmpty() ? ""
                        : NetUtil.countryFa(VpnEngineService.exitLoc) + " · ";
                String traffic = "  ↓ " + bytes(VpnEngineService.downloadBytes())
                        + "  ↑ " + bytes(VpnEngineService.uploadBytes());
                setTextIfChanged(exitTextTv, country + ip + traffic);
            }
        }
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
            {"firefox", "فایرفاکس",
                    "VPN رایگان داخلی فایرفاکس با حساب موزیلای خودت؛ ماهانه ۵۰ گیگ، حدود ۳۳ کشور."},
            {"xray", "Xray",
                    "کانفیگ خودت: VLESS / VMess / Trojan / Shadowsocks یا لینک اشتراک، از تب پروفایل."},
    };
    private static final int[] ENGINE_ICONS = {IconView.BOLT, IconView.PSIPHON,
            IconView.INFINITY, IconView.ROUTE, IconView.LAYERS, IconView.KEY,
            IconView.GLOBE, IconView.NODES};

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
        page.addView(historyCard());
        page.addView(linksRow());
        page.addView(copyright());
        return scroll(page);
    }

    /**
     * v4.9 connection history (shirokhorshid server-history /
     * transfer-stats ideas): recent sessions with a duration bar
     * chart, totals, and clear. No IPs are stored (ConnHistory).
     */
    private View historyCard() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setLayoutDirection(dir());
        wrap.addView(sectionLabel("تاریخچه‌ی اتصال"));
        LinearLayout card = card();
        card.setPadding(dp(18), dp(14), dp(18), dp(14));
        java.util.List<ConnHistory.Entry> history = ConnHistory.decode(
                prefs().getString("conn_history", ""));
        if (history.isEmpty()) {
            LinearLayout empty = row();
            empty.addView(iconTile(IconView.HISTORY, VIOLET, CARD2),
                    new LinearLayout.LayoutParams(dp(46), dp(46)));
            TextView t = tv("هنوز اتصال ثبت‌شده‌ای نیست؛ بعد از اولین "
                    + "اتصال و قطع آن، اینجا دیده می‌شود.",
                    13, MUTED, false);
            t.setPadding(0, 0, dp(14), 0);
            t.setLineSpacing(dp(3), 1f);
            empty.addView(t, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            card.addView(empty);
        } else {
            TextView totals = tv(I18n.t("مجموع: ↓ ")
                    + bytes(ConnHistory.totalDown(history))
                    + "  ↑ " + bytes(ConnHistory.totalUp(history))
                    + "  ·  " + faNum(history.size())
                    + I18n.t(" اتصال"), 13, TXT, true);
            totals.setTextDirection(View.TEXT_DIRECTION_LTR);
            totals.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            card.addView(totals);
            HistoryChartView chart = new HistoryChartView(this,
                    ConnHistory.chartFractions(history, 14),
                    Theme.chartBar());
            chart.setContentDescription(I18n.t("نمودار مدت اتصال‌های اخیر"));
            LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(72));
            chLp.topMargin = dp(12);
            chLp.bottomMargin = dp(6);
            card.addView(chart, chLp);
            int shown = Math.min(history.size(), 8);
            for (int i = 0; i < shown; i++) {
                ConnHistory.Entry e = history.get(i);
                if (i > 0) card.addView(divider());
                LinearLayout cell = row();
                cell.setPadding(0, dp(9), 0, dp(9));
                cell.setMinimumHeight(dp(48));
                if (e.country.length() == 2) {
                    UiViews.FlagView fv = new UiViews.FlagView(this);
                    fv.setCode(e.country);
                    cell.addView(fv,
                            new LinearLayout.LayoutParams(dp(30), dp(30)));
                } else {
                    cell.addView(iconTile(IconView.GLOBE, VIOLET, CARD2),
                            new LinearLayout.LayoutParams(dp(30), dp(30)));
                }
                LinearLayout texts = new LinearLayout(this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setLayoutDirection(dir());
                texts.setPadding(0, 0, dp(12), 0);
                String when = new java.text.SimpleDateFormat(
                        "MM/dd HH:mm", Locale.US)
                        .format(new java.util.Date(e.endedAtMs));
                texts.addView(tv(engineDisplay(e.engine)
                        + (e.country.isEmpty() ? ""
                                : " · " + NetUtil.countryFa(e.country)),
                        14, TXT, true));
                texts.addView(tv(when + " · " + faClock(e.durationSec)
                        + " · ↓ " + bytes(e.downBytes)
                        + " ↑ " + bytes(e.upBytes)
                        + (e.pingMs >= 0
                                ? " · " + faNum(e.pingMs) + " ms" : ""),
                        11, MUTED, false));
                cell.addView(texts, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                card.addView(cell);
            }
            TextView clear = tv("پاک‌کردن تاریخچه", 13, Theme.danger(), true);
            clear.setGravity(Gravity.CENTER);
            clear.setPadding(dp(12), dp(12), dp(12), dp(6));
            clear.setContentDescription(I18n.t("پاک‌کردن تاریخچه"));
            clear.setOnClickListener(v -> {
                prefs().edit().remove("conn_history").apply();
                showTab(6);
            });
            card.addView(clear);
        }
        wrap.addView(card);
        return wrap;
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
                new int[]{Theme.autoTop(autoSel),
                        Theme.autoBottom(autoSel)});
        autoBg.setCornerRadius(dp(18));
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
                {"خانواده‌ی وارپ", "masque", "warp"},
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
                    sel.setColor(Theme.selected());
                    sel.setCornerRadius(dp(18));
                    cell.setBackground(sel);
                }
                cell.addView(iconTile(ENGINE_ICONS[ei],
                                selected ? VIOLET : MUTED, CARD2),
                        new LinearLayout.LayoutParams(dp(44), dp(44)));
                TextView name = tv(e[1], 15,
                        TXT, true);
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
                    d.setBackgroundColor(Theme.divider());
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
        adv.setBackground(roundedBg(CARD, 18, BORDER));
        adv.setElevation(dp(2));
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
                circleBtn(IconView.GLOBE, VIOLET, "فایرفاکس")));
        boolean signedIn = FirefoxAuth.isSessionToken(
                Store.firefoxSession(this));
        boolean busy = VpnEngineService.running
                || VpnEngineService.connecting;
        LinearLayout connectCard = card();
        LinearLayout head = row();
        TextView symbol = previewTv("F", 16,
                VIOLET, true);
        symbol.setGravity(Gravity.CENTER);
        symbol.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        symbol.setTextDirection(View.TEXT_DIRECTION_LTR);
        symbol.setBackground(roundedBg(
                Theme.accentSoft(), 12, 0));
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
        TextView note = tv(I18n.t("با حساب خودت، ماهانه ۵۰ گیگ رایگان. "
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
                    Theme.danger(), false);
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
        login.setOnClickListener(v -> onFirefoxLoginClicked());
        box.addView(login);
        if (signedIn) {
            // v4.8: accounts that signed in before enrollment
            // existed (or whose enroll failed) get Guardian
            // enrollment on its own; without it fetchPass is 403.
            LinearLayout enroll = outlineButton(
                    "فعال‌سازی VPN فایرفاکس", -1);
            enroll.setOnClickListener(v -> {
                Intent i = new Intent(this, FirefoxLoginActivity.class);
                i.putExtra(FirefoxLoginActivity.EXTRA_ENROLL_ONLY, true);
                startActivityForResult(i, REQ_FIREFOX);
            });
            box.addView(enroll);
        }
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

    /**
     * v4.4/v4.6 sign-in entry (v4.7's internal Psiphon-DE route
     * was removed in v4.8 at the owner's request): Mozilla
     * region-blocks account creation from Iranian IPs and this app
     * is excluded from its own TUN, so sign-in must ride a
     * connected engine. Engine up -> open sign-in proxied through
     * the chain HTTP inbound. No engine -> offer one-tap smart
     * connect first (sign-in then opens automatically, proxied);
     * continuing direct stays possible, with the honest warning.
     * After sign-in, FirefoxLoginActivity enrolls the account
     * with Guardian (v4.8) so fetchPass stops returning 403.
     */
    private void onFirefoxLoginClicked() {
        if (VpnEngineService.running) {
            openFirefoxSignIn();
            return;
        }
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setLayoutDirection(dir());
        content.addView(sheetHead(5, "ساخت حساب موزیلا از ایران مسدود است",
                "موزیلا ساخت حساب و فایرفاکس را برای IP ایران محدود کرده است. اول با انتخاب هوشمند وصل شو تا صفحه‌ی ورود از مسیر همان موتور باز شود و موزیلا IP کشور دیگری ببیند؛ بعد وارد شو یا حساب بساز."));
        final Dialog[] holder = new Dialog[1];
        LinearLayout go = primaryButton("اتصال هوشمند و ادامه‌ی ورود", -1);
        go.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            pendingFirefoxLogin = true;
            pendingFirefoxLoginSince = System.currentTimeMillis();
            startConnect("auto", false, false);
        });
        content.addView(go);
        LinearLayout direct = outlineButton("ادامه بدون اتصال", -1);
        direct.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            openFirefoxSignIn();
        });
        content.addView(direct);
        LinearLayout cancel = outlineButton("انصراف", -1);
        cancel.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
        });
        content.addView(cancel);
        holder[0] = showSheet(content);
    }

    private void openFirefoxSignIn() {
        startActivityForResult(new Intent(this,
                FirefoxLoginActivity.class), REQ_FIREFOX);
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
        styleInput(input);
        content.addView(input);
        final Dialog[] holder = new Dialog[1];
        LinearLayout save = primaryButton("ذخیره", -1);
        save.setOnClickListener(v -> {
            String token = input.getText().toString().trim();
            if (FirefoxAuth.isSessionToken(token)) {
                boolean saved = Store.saveFirefoxSession(this, token, "");
                if (saved && token.equals(Store.firefoxSession(this))) {
                    toast("توکن ذخیره شد ✅");
                    Store.setFirefoxEnrolled(this, false);
                    if (holder[0] != null) holder[0].dismiss();
                    refreshFirefoxPanel();
                    // v5.0: activation is automatic after sign-in,
                    // including the token-paste path (the v4.8 gap):
                    // enroll with Guardian right away, no manual
                    // button needed. The button stays as fallback.
                    toast("در حال فعال‌سازی VPN فایرفاکس…");
                    Intent enroll = new Intent(this,
                            FirefoxLoginActivity.class);
                    enroll.putExtra(
                            FirefoxLoginActivity.EXTRA_ENROLL_ONLY, true);
                    startActivityForResult(enroll, REQ_FIREFOX);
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

    private String beastLabel(int workers) {
        return workers <= 0
                ? I18n.t("خودکار (پیش‌فرض هسته)")
                : faNum(workers) + I18n.t(" کارگر موازی");
    }

    /** One selectable Psiphon protocol group / single protocol. */
    private View protocolCell(String key, String label, String hint) {
        boolean selected = key.equals(psiphonProtocol());
        LinearLayout cell = row();
        cell.setPadding(dp(10), dp(11), dp(10), dp(11));
        cell.setMinimumHeight(dp(48));
        if (selected) {
            GradientDrawable sel = new GradientDrawable();
            sel.setColor(Theme.selected());
            sel.setCornerRadius(dp(16));
            cell.setBackground(sel);
        }
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutDirection(dir());
        TextView name = tv(label, 14, selected ? VIOLET : TXT, selected);
        if (key.startsWith("proto:")) {
            name.setTextDirection(View.TEXT_DIRECTION_LTR);
            name.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        texts.addView(name);
        if (hint != null && !hint.isEmpty()) {
            texts.addView(tv(hint, 11, MUTED, false));
        }
        cell.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        cell.addView(new UiViews.RadioView(this, selected),
                new LinearLayout.LayoutParams(dp(24), dp(24)));
        cell.setContentDescription(I18n.t(label)
                + (selected ? I18n.t(" (انتخاب‌شده)") : ""));
        cell.setOnClickListener(v -> {
            prefs().edit().putString("psiphon_protocol", key).apply();
            protocolOpen = false;
            showTab(1);
        });
        return cell;
    }

    /** Settings toggle row with a tinted Switch (v4.9 privacy). */
    private View toggleRow(int icon, String title, String hint,
                           boolean on,
                           java.util.function.Consumer<Boolean> apply) {
        LinearLayout cell = row();
        cell.setPadding(dp(4), dp(10), dp(4), dp(10));
        cell.setMinimumHeight(dp(56));
        cell.addView(iconTile(icon, VIOLET, CARD2),
                new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutDirection(dir());
        texts.setPadding(0, 0, dp(14), 0);
        texts.addView(tv(title, 15, TXT, true));
        if (hint != null && !hint.isEmpty()) {
            TextView h = tv(hint, 12, MUTED, false);
            h.setLineSpacing(dp(3), 1f);
            texts.addView(h);
        }
        cell.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(on);
        sw.setThumbTintList(ColorStateList.valueOf(
                on ? VIOLET : FAINT));
        sw.setTrackTintList(ColorStateList.valueOf(
                on ? Theme.selected() : CARD2));
        sw.setContentDescription(I18n.t(title));
        sw.setOnCheckedChangeListener((btn, checked) -> {
            ((Switch) btn).setThumbTintList(ColorStateList.valueOf(
                    checked ? VIOLET : FAINT));
            apply.accept(checked);
        });
        cell.addView(sw);
        cell.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        return cell;
    }

    // ---------- advanced sub-page ----------

    private View advancedTab() {
        LinearLayout page = new LinearLayout(this);
        FrameLayout back = circleBtn(chevBack(), VIOLET, "برگشت");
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
                sel.setColor(Theme.selected());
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
                sel.setColor(Theme.selected());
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
                d.setBackgroundColor(Theme.divider());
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
                : I18n.EN ? NetUtil.countryFa(curRegion)
                        : ScanPlan.regionLabelFa(curRegion),
                14, VIOLET, true);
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
                    sel.setColor(Theme.selected());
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
                TextView name = tv(I18n.EN && !r[0].isEmpty()
                        ? NetUtil.countryFa(r[0]) : r[1],
                        14, selected ? VIOLET : TXT, selected);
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

        // v4.9 Psiphon protocol preference + Beast Mode workers
        // (shirokhorshid ideas only; PsiphonConfig has the truth
        // table incl. why Inproxy/WebRTC is not offered).
        page.addView(sectionLabel("سایفون"));
        LinearLayout protoCard = card();
        protoCard.setPadding(dp(18), dp(8), dp(18), dp(8));
        LinearLayout protoRow = row();
        protoRow.setPadding(0, dp(8), 0, dp(8));
        protoRow.addView(iconTile(IconView.PSIPHON, VIOLET, CARD2),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout protoTexts = new LinearLayout(this);
        protoTexts.setOrientation(LinearLayout.VERTICAL);
        protoTexts.setLayoutDirection(dir());
        protoTexts.setPadding(0, 0, dp(14), 0);
        protoTexts.addView(tv("پروتکل تونل سایفون", 15, TXT, true));
        protoTexts.addView(tv(PsiphonConfig.prefLabelFa(psiphonProtocol()),
                12, MUTED, false));
        protoRow.addView(protoTexts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        IconView protoChev = new IconView(this,
                protocolOpen ? IconView.CHEV_U : IconView.CHEV_D, FAINT);
        protoRow.addView(protoChev,
                new LinearLayout.LayoutParams(dp(18), dp(18)));
        protoRow.setContentDescription(I18n.t("پروتکل تونل سایفون"));
        protoRow.setOnClickListener(v -> {
            protocolOpen = !protocolOpen;
            showTab(1);
        });
        protoCard.addView(protoRow);
        if (protocolOpen) {
            for (String[] g : PsiphonConfig.PROTOCOL_GROUPS) {
                protoCard.addView(protocolCell(g[0], g[1], g[2]));
            }
            TextView singleLabel = tv("پروتکل تکی", 12, FAINT, true);
            singleLabel.setPadding(dp(10), dp(12), dp(10), dp(4));
            protoCard.addView(singleLabel);
            for (String proto : PsiphonConfig.ALL_PROTOCOLS) {
                protoCard.addView(protocolCell("proto:" + proto, proto,
                        PsiphonConfig.isUdpProtocol(proto)
                                ? "UDP؛ فقط سایفون مستقیم" : ""));
            }
            TextView inproxyNote = tv(
                    "Inproxy (WebRTC) در هسته‌ی فعلی فعال نیست و "
                            + "قابل انتخاب نیست.", 12, MUTED, false);
            inproxyNote.setPadding(dp(10), dp(10), dp(10), dp(8));
            inproxyNote.setLineSpacing(dp(3), 1f);
            protoCard.addView(inproxyNote);
        }
        page.addView(protoCard);

        LinearLayout beastCard = card();
        beastCard.setPadding(dp(18), dp(14), dp(18), dp(14));
        LinearLayout beastHead = row();
        beastHead.addView(iconTile(IconView.BOLT, VIOLET, CARD2),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout beastTexts = new LinearLayout(this);
        beastTexts.setOrientation(LinearLayout.VERTICAL);
        beastTexts.setLayoutDirection(dir());
        beastTexts.setPadding(0, 0, dp(14), 0);
        beastTexts.addView(tv("حالت Beast (کارگرهای موازی سایفون)",
                15, TXT, true));
        final TextView beastVal = tv(beastLabel(psiphonWorkers()),
                12, MUTED, false);
        beastTexts.addView(beastVal);
        beastHead.addView(beastTexts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        beastCard.addView(beastHead);
        SeekBar beastBar = new SeekBar(this);
        beastBar.setMax(PsiphonConfig.MAX_WORKERS);
        beastBar.setProgress(psiphonWorkers());
        beastBar.setProgressTintList(ColorStateList.valueOf(VIOLET_DEEP));
        beastBar.setThumbTintList(ColorStateList.valueOf(VIOLET));
        beastBar.setContentDescription(
                I18n.t("حالت Beast (کارگرهای موازی سایفون)"));
        beastBar.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
                    @Override
                    public void onProgressChanged(SeekBar bar, int v,
                                                  boolean fromUser) {
                        beastVal.setText(beastLabel(v));
                    }
                    @Override
                    public void onStartTrackingTouch(SeekBar bar) {}
                    @Override
                    public void onStopTrackingTouch(SeekBar bar) {
                        prefs().edit().putInt("psiphon_workers",
                                PsiphonConfig.normalizeWorkers(
                                        bar.getProgress())).apply();
                    }
                });
        LinearLayout.LayoutParams beastLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        beastLp.topMargin = dp(10);
        beastCard.addView(beastBar, beastLp);
        TextView beastNote = tv(
                "تلاش‌های هم‌زمان برای پیدا کردن سرور سایفون. "
                        + "بیشتر یعنی اتصال سریع‌تر روی شبکه‌های سخت، "
                        + "ولی مصرف باتری و داده‌ی بیشتر. صفر یعنی "
                        + "پیش‌فرض خود هسته.", 12, MUTED, false);
        beastNote.setLineSpacing(dp(3), 1f);
        beastCard.addView(beastNote);
        page.addView(beastCard);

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
            boolean selected = lg[0].equals(Store.language(this));
            LinearLayout cell = row();
            cell.setPadding(dp(12), dp(15), dp(12), dp(15));
            if (selected) {
                GradientDrawable sel = new GradientDrawable();
                sel.setColor(Theme.selected());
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
                if (lg[0].equals(Store.language(this))) return;
                Store.setLanguage(this, lg[0]);
                I18n.EN = "en".equals(lg[0]);
                recreate();
            });
            langGroup.addView(cell);
        }
        page.addView(langGroup);

        // Theme selector (v4.6 dark/light; v4.9 + AMOLED + accent).
        LinearLayout themeLabel = row();
        themeLabel.setPadding(dp(20), dp(14), dp(20), dp(6));
        IconView themeIcon = new IconView(this, IconView.HEX, VIOLET);
        themeLabel.addView(themeIcon,
                new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView themeTitle = tv("تم برنامه", 15, TXT, true);
        themeTitle.setPadding(0, 0, dp(8), 0);
        themeLabel.addView(themeTitle);
        page.addView(themeLabel);
        LinearLayout themeGroup = card();
        themeGroup.setPadding(dp(10), dp(6), dp(10), dp(6));
        String[][] themes = {{"light", "روشن"}, {"dark", "تیره"},
                {"amoled", "AMOLED (مشکی خالص)"}};
        for (String[] th : themes) {
            boolean selected = th[0].equals(Theme.mode);
            LinearLayout cell = row();
            cell.setPadding(dp(12), dp(15), dp(12), dp(15));
            cell.setMinimumHeight(dp(52));
            if (selected) {
                GradientDrawable sel = new GradientDrawable();
                sel.setColor(Theme.selected());
                sel.setCornerRadius(dp(18));
                cell.setBackground(sel);
            }
            cell.addView(new UiViews.RadioView(this, selected),
                    new LinearLayout.LayoutParams(dp(28), dp(28)));
            TextView name = tv(th[1], 15, selected ? VIOLET : TXT, true);
            name.setPadding(0, 0, dp(14), 0);
            cell.addView(name, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            cell.setContentDescription(I18n.t(th[1])
                    + (selected ? I18n.t(" (انتخاب‌شده)") : ""));
            cell.setOnClickListener(v -> {
                if (th[0].equals(Theme.mode)) return;
                Theme.setMode(this, th[0]);
                recreate();
            });
            themeGroup.addView(cell);
        }
        page.addView(themeGroup);

        // Accent colour (v4.9; v6.0 brand navy default).
        LinearLayout accentLabel = row();
        accentLabel.setPadding(dp(20), dp(14), dp(20), dp(6));
        accentLabel.addView(new IconView(this, IconView.LAYERS, VIOLET),
                new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView accentTitle = tv("رنگ تأکیدی", 15, TXT, true);
        accentTitle.setPadding(0, 0, dp(8), 0);
        accentLabel.addView(accentTitle);
        page.addView(accentLabel);
        LinearLayout accentCard = card();
        accentCard.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout swatches = row();
        swatches.setGravity(Gravity.CENTER);
        String[][] accents = {{"navy", "سرمه‌ای"}, {"teal", "سبزآبی"},
                {"blue", "آبی"}, {"rose", "صورتی"}};
        for (String[] ac : accents) {
            boolean selected = ac[0].equals(Theme.accent);
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            FrameLayout dot = new FrameLayout(this);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(Theme.accentSwatch(ac[0]));
            if (selected) {
                dotBg.setStroke(Math.max(2, dp(2)), TXT);
            }
            dot.setBackground(dotBg);
            if (selected) {
                IconView check = new IconView(this, IconView.CHECK,
                        Color.WHITE);
                FrameLayout.LayoutParams ckLp =
                        new FrameLayout.LayoutParams(dp(20), dp(20));
                ckLp.gravity = Gravity.CENTER;
                dot.addView(check, ckLp);
            }
            item.addView(dot, new LinearLayout.LayoutParams(dp(44), dp(44)));
            TextView acName = tv(ac[1], 12,
                    selected ? VIOLET : MUTED, selected);
            acName.setGravity(Gravity.CENTER);
            acName.setPadding(0, dp(6), 0, 0);
            item.addView(acName);
            item.setMinimumHeight(dp(64));
            item.setContentDescription(I18n.t(ac[1])
                    + (selected ? I18n.t(" (انتخاب‌شده)") : ""));
            item.setOnClickListener(v -> {
                if (ac[0].equals(Theme.accent)) return;
                Theme.setAccent(this, ac[0]);
                recreate();
            });
            swatches.addView(item, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        accentCard.addView(swatches);
        page.addView(accentCard);

        // Privacy (v4.9): hide exit IP + stealth launcher icon.
        page.addView(sectionLabel("حریم خصوصی"));
        LinearLayout privacyCard = card();
        privacyCard.setPadding(dp(14), dp(6), dp(14), dp(6));
        privacyCard.addView(toggleRow(IconView.EYE_OFF,
                "مخفی‌کردن IP خروجی",
                "IP خروجی در صفحه‌ی اصلی پوشیده نمایش داده می‌شود.",
                hideIp(),
                on -> prefs().edit().putBoolean("hide_ip", on).apply()));
        privacyCard.addView(divider());
        privacyCard.addView(toggleRow(IconView.LOCK,
                "آیکن مخفی (یادداشت‌ها)",
                "نام و آیکن برنامه در لانچر به «یادداشت‌ها» عوض "
                        + "می‌شود. ممکن است چند ثانیه طول بکشد تا "
                        + "لانچر آیکن تازه را نشان دهد.",
                stealthOn(),
                on -> {
                    setStealth(on);
                    toast(on ? "آیکن مخفی فعال شد"
                            : "آیکن اصلی برگشت");
                }));
        page.addView(privacyCard);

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
        d.setBackgroundColor(Theme.divider());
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
        pill.setBackground(glassBg(Theme.pillBg(), 999,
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
        gaugeBox.setBackground(roundedBg(CARD, 18, BORDER));
        gaugeBox.setElevation(dp(2));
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
        gbLp.setMargins(dp(20), dp(6), dp(20), dp(6));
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
        d.setBackgroundColor(Theme.divider());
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
                new int[]{Theme.featureTop(), Theme.featureBottom()});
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
            numBg.setColor(Theme.numBg());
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
                                + I18n.t("WARP روی WireGuard و Xray با کانفیگ خودت. ")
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
                d.setBackgroundColor(Theme.divider());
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
                            + I18n.t("انتخاب پروتکل سایفون، حالت Beast، تاریخچه‌ی اتصال و آیکن مخفی با الهام از shirokhorshid-android (GPL-3.0)؛ فقط ایده، بدون برداشتن کد.\n\n")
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
        FrameLayout addBtn = circleBtn(IconView.PLUS, VIOLET, "افزودن پروفایل");
        addBtn.setOnClickListener(v -> addProfileDialog());
        page.addView(pageHeader("پروفایل‌های Xray",
                "مدیریت کانفیگ‌ها و لینک‌های اشتراک", addBtn));
        // v4.5: surface Store failures instead of silent loss.
        String storeErr = Store.lastError();
        if (storeErr != null && !storeErr.isEmpty()) {
            LinearLayout errCard = card();
            errCard.setBackground(glassBg(Theme.dangerBg(),
                    20, Theme.dangerBorder()));
            TextView errTv = tv(I18n.t("خطای ذخیره‌سازی: ") + storeErr,
                    12, Theme.dangerBody(), false);
            errTv.setLineSpacing(dp(4), 1f);
            errCard.addView(errTv);
            page.addView(errCard);
        }

        page.addView(subscriptionsCard());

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
                if (isSelected) {
                    c.setBackground(roundedBg(Theme.selected(), 18,
                            Theme.violetDeep()));
                }
                LinearLayout cell = row();
                UiViews.FlagView pf = new UiViews.FlagView(this);
                pf.setCode("");
                LinearLayout.LayoutParams pfLp =
                        new LinearLayout.LayoutParams(dp(38), dp(38));
                pfLp.setMarginEnd(dp(12));
                cell.addView(pf, pfLp);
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
                cell.addView(new UiViews.RadioView(this, isSelected),
                        new LinearLayout.LayoutParams(dp(26), dp(26)));
                c.addView(cell);
                c.setContentDescription(p.name);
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
        pingLabelTv = tv(pingRunning ? "در حال تست پینگ…"
                : "تست پینگ همهٔ پروفایل‌ها", 13, MUTED, false);
        pingLabelTv.setPadding(0, 0, dp(8), 0);
        pingRow.addView(pingLabelTv);
        pingRow.setContentDescription(I18n.t("تست پینگ همهٔ پروفایل‌ها"));
        pingRow.setOnClickListener(v -> pingAllProfiles());
        page.addView(pingRow);
        // v4.5: cancel for the parallel ping run.
        pingCancelRow = row();
        pingCancelRow.setGravity(Gravity.CENTER);
        pingCancelRow.setPadding(dp(16), dp(4), dp(16), dp(10));
        TextView pingCancelLabel = tv("لغو تست پینگ", 13,
                Theme.danger(), true);
        pingCancelRow.addView(pingCancelLabel);
        pingCancelRow.setContentDescription(I18n.t("لغو تست پینگ"));
        pingCancelRow.setVisibility(pingRunning ? View.VISIBLE : View.GONE);
        pingCancelRow.setOnClickListener(v -> cancelPing());
        page.addView(pingCancelRow);

        // v4.5: encrypted profile backup export/import (SAF).
        // Crypto lives in ProfileBackup: AES-256-GCM, key in the
        // AndroidKeyStore (same device/install only).
        LinearLayout backupExport = outlineButton(
                "خروجی پشتیبان رمزگذاری‌شده‌ی پروفایل‌ها", IconView.SHARE);
        backupExport.setOnClickListener(v -> startBackupExport());
        page.addView(backupExport);
        LinearLayout backupImport = outlineButton(
                "بازیابی پشتیبان پروفایل‌ها", IconView.DOWNLOAD);
        backupImport.setOnClickListener(v -> startBackupImport());
        page.addView(backupImport);
        TextView backupNote = tv("فایل پشتیبان با کلید همین گوشی "
                + "رمزگذاری می‌شود و فقط روی همین گوشی و همین نصب "
                + "قابل بازیابی است (نه گوشی دیگر یا بعد از حذف اپ). "
                + "بازیابی، پروفایل‌های داخل فایل را به فهرست اضافه "
                + "می‌کند.", 12, FAINT, false);
        backupNote.setGravity(Gravity.CENTER);
        backupNote.setPadding(dp(20), dp(2), dp(20), dp(8));
        backupNote.setLineSpacing(dp(4), 1f);
        page.addView(backupNote);

        LinearLayout info = card();
        LinearLayout infoRow = row();
        IconView infoIcon = new IconView(this, IconView.INFO, VIOLET);
        infoRow.addView(infoIcon, new LinearLayout.LayoutParams(dp(22), dp(22)));
        TextView infoTv = tv("موتورهای WARP و MASQUE به کانفیگ دستی نیاز ندارند.",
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

    // ---- v5.0 Xray subscription management ----
    // Defaults ship with the app; every link is editable/removable.
    // Refresh fetches all together (through the tunnel when one is
    // up), merges/dedupes, pings new configs and selects the best.
    // The same refresh runs automatically after every successful
    // connection (VpnEngineService), any engine.

    private View subscriptionsCard() {
        LinearLayout card = card();
        LinearLayout head = row();
        head.addView(iconTile(IconView.LINK, VIOLET, CARD2),
                new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutDirection(dir());
        texts.setPadding(0, 0, dp(12), 0);
        texts.addView(tv("لینک‌های اشتراک Xray", 15, TXT, true));
        long at = Store.subsUpdatedAt(this);
        String sub = at > 0
                ? I18n.t("آخرین به‌روزرسانی: ")
                        + new java.text.SimpleDateFormat("HH:mm",
                                Locale.US).format(new java.util.Date(at))
                        + I18n.t(" · بعد از هر اتصال خودکار به‌روز می‌شود")
                : I18n.t("بعد از هر اتصال موفق خودکار به‌روز می‌شود");
        TextView subTv = tv(sub, 12, MUTED, false);
        subTv.setPadding(0, dp(2), 0, 0);
        subTv.setLineSpacing(dp(3), 1f);
        texts.addView(subTv);
        head.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(head);

        java.util.List<String> subs = Store.subscriptions(this);
        if (subs.isEmpty()) {
            TextView none = tv("لینک اشتراکی نیست؛ یکی اضافه کن.",
                    13, MUTED, false);
            none.setPadding(0, dp(12), 0, 0);
            card.addView(none);
        }
        for (String url : subs) {
            int count = 0;
            for (Profile prof : profiles) {
                if (url.equals(prof.source)) count++;
            }
            LinearLayout r = row();
            r.setPadding(0, dp(12), 0, 0);
            LinearLayout rt = new LinearLayout(this);
            rt.setOrientation(LinearLayout.VERTICAL);
            rt.setLayoutDirection(dir());
            TextView name = tv(Subscriptions.label(url), 13, TXT, true);
            name.setTextDirection(View.TEXT_DIRECTION_LTR);
            name.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            rt.addView(name);
            TextView meta = tv(faNum(count)
                    + I18n.t(" کانفیگ · برای ویرایش یا حذف بزن"),
                    11, MUTED, false);
            meta.setPadding(0, dp(2), 0, 0);
            rt.addView(meta);
            r.addView(rt, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            r.addView(new IconView(this, chevFwd(), FAINT),
                    new LinearLayout.LayoutParams(dp(18), dp(18)));
            r.setContentDescription(Subscriptions.label(url));
            final String editUrl = url;
            r.setOnClickListener(v -> editSubscriptionDialog(editUrl));
            card.addView(r);
        }

        LinearLayout update = primaryButton(
                subsRefreshingUi ? "در حال به‌روزرسانی…"
                        : "به‌روزرسانی اشتراک‌ها", IconView.DOWNLOAD);
        ((LinearLayout.LayoutParams) update.getLayoutParams())
                .setMargins(0, dp(14), 0, 0);
        update.setOnClickListener(v -> refreshSubscriptions(true));
        card.addView(update);
        LinearLayout addSub = outlineButton(
                "افزودن لینک اشتراک", IconView.PLUS);
        ((LinearLayout.LayoutParams) addSub.getLayoutParams())
                .setMargins(0, dp(8), 0, 0);
        addSub.setOnClickListener(v -> editSubscriptionDialog(null));
        card.addView(addSub);
        return card;
    }

    /** Add (url==null) or edit/remove one subscription link. */
    private void editSubscriptionDialog(final String existingUrl) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setLayoutDirection(dir());
        content.addView(sheetHead(5,
                existingUrl == null ? "افزودن لینک اشتراک"
                        : "ویرایش لینک اشتراک",
                "فقط لینک HTTPS پذیرفته می‌شود."));
        EditText input = new EditText(this);
        input.setHint("https://…");
        input.setHintTextColor(FAINT);
        input.setTextColor(TXT);
        input.setTextSize(13);
        input.setTextDirection(View.TEXT_DIRECTION_LTR);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI);
        if (existingUrl != null) input.setText(existingUrl);
        styleInput(input);
        content.addView(input);
        final Dialog[] holder = new Dialog[1];
        LinearLayout save = primaryButton("ذخیره و به‌روزرسانی", -1);
        save.setOnClickListener(v -> {
            String url = Subscriptions.normalizeUrl(
                    input.getText().toString());
            if (url.isEmpty()) {
                toast("لینک اشتراک باید HTTPS باشد؛ لینک http ناامن پذیرفته نمی‌شود");
                return;
            }
            java.util.List<String> subs =
                    new ArrayList<>(Store.subscriptions(this));
            if (existingUrl != null) subs.remove(existingUrl);
            if (!subs.contains(url)) subs.add(url);
            Store.setSubscriptions(this, subs);
            if (holder[0] != null) holder[0].dismiss();
            refreshSubscriptions(true);
        });
        content.addView(save);
        if (existingUrl != null) {
            LinearLayout remove = outlineButton("حذف این اشتراک", -1);
            remove.setOnClickListener(v -> {
                java.util.List<String> subs =
                        new ArrayList<>(Store.subscriptions(this));
                subs.remove(existingUrl);
                Store.setSubscriptions(this, subs);
                if (holder[0] != null) holder[0].dismiss();
                // Rebuild merged list without the removed source.
                refreshSubscriptions(true);
            });
            content.addView(remove);
        }
        LinearLayout cancel = outlineButton("لغو", -1);
        cancel.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
        });
        content.addView(cancel);
        holder[0] = showSheet(content);
    }

    private void refreshSubscriptions(boolean toastResult) {
        if (subsRefreshingUi || SubUpdater.isRefreshing()) {
            toast("در حال به‌روزرسانی…");
            return;
        }
        subsRefreshingUi = true;
        toast("در حال گرفتن لینک اشتراک…");
        boolean started = SubUpdater.refreshAsync(this,
                VpnEngineService.running, (ok, summary, total) ->
                        runOnUiThread(() -> {
                            subsRefreshingUi = false;
                            profiles = Store.load(this);
                            lastSubsUpdatedSeen =
                                    Store.subsUpdatedAt(this);
                            if (toastResult) toast(summary);
                            if (tab == 4) showTab(4);
                        }));
        if (!started) subsRefreshingUi = false;
    }

    private String pingText(long ping) {
        return ping > 0 ? I18n.t("پینگ ") + faNum(ping) + " ms"
                : ping == -2 ? I18n.t("پاسخ نداد") : I18n.t("پینگ تست نشده");
    }

    /** White/navy rounded input field for sheet dialogs (v6.0). */
    private void styleInput(EditText input) {
        input.setBackground(roundedBg(Theme.inputBg(), 14, BORDER));
        input.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(12), 0, dp(4));
        input.setLayoutParams(lp);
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
                new int[]{Theme.sheetTop(), Theme.sheetBottom()});
        bg.setCornerRadii(new float[]{dp(24), dp(24), dp(24), dp(24), 0, 0, 0, 0});
        bg.setStroke(Math.max(1, dp(1)), BORDER);
        sheet.setBackground(bg);
        sheet.setPadding(dp(22), dp(12), dp(22), dp(22));
        View handle = new View(this);
        GradientDrawable handleBg = new GradientDrawable();
        handleBg.setColor(Theme.sheetHandle());
        handleBg.setCornerRadius(dp(3));
        handle.setBackground(handleBg);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(52), dp(5));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.setMargins(0, 0, 0, dp(8));
        sheet.addView(handle, hLp);
        FrameLayout close = circleBtn(IconView.CLOSE, MUTED, "بستن");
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
            window.setDimAmount(0.45f);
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
        inputBg.setColor(Theme.inputBg());
        inputBg.setCornerRadius(dp(14));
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
            // v5.0: a pasted subscription link is SAVED as a
            // subscription (editable/removable in the Profiles
            // tab) and refreshed with the rest, so it also joins
            // the after-every-connection auto-update.
            String url = Subscriptions.normalizeUrl(trimmed);
            if (url.isEmpty()) {
                toast("لینک اشتراک باید HTTPS باشد؛ لینک http ناامن پذیرفته نمی‌شود");
                return;
            }
            java.util.List<String> subs =
                    new ArrayList<>(Store.subscriptions(this));
            if (!subs.contains(url)) {
                subs.add(url);
                Store.setSubscriptions(this, subs);
            }
            refreshSubscriptions(true);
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

    /** Reflect ping run state in the profiles tab (if built). */
    private void updatePingUi() {
        if (pingLabelTv != null) {
            pingLabelTv.setText(I18n.t(pingRunning
                    ? "در حال تست پینگ…" : "تست پینگ همهٔ پروفایل‌ها"));
        }
        if (pingCancelRow != null) {
            pingCancelRow.setVisibility(
                    pingRunning ? View.VISIBLE : View.GONE);
        }
    }

    /** Cancel the running ping batch: queued probes are dropped,
     *  in-flight probes finish in the background but their results
     *  are discarded (generation check). */
    private void cancelPing() {
        if (!pingRunning) return;
        pingCancelled.set(true);
        pingGeneration.incrementAndGet();
        if (pingPool != null) pingPool.shutdownNow();
        pingRunning = false;
        updatePingUi();
        toast("تست پینگ لغو شد");
    }

    /**
     * v4.5 parallel ping: pool of 6 over a snapshot, results
     * applied by link on the UI thread. onDone runs on the UI
     * thread with (bestLink, bestPing, completed) when the batch
     * finishes normally; it is not called after a cancel.
     */
    private void runParallelPing(final List<PingSnap> snap,
            final java.util.function.BiConsumer<String, Long> onDone) {
        pingRunning = true;
        pingCancelled.set(false);
        final int gen = pingGeneration.incrementAndGet();
        updatePingUi();
        final ExecutorService pool = Executors.newFixedThreadPool(4); // v5.1 battery
        pingPool = pool;
        new Thread(() -> {
            App.initCore(this);
            final CountDownLatch latch = new CountDownLatch(snap.size());
            final Object lock = new Object();
            final String[] bestLink = {null};
            final long[] bestPing = {Long.MAX_VALUE};
            for (PingSnap sp : snap) {
                pool.execute(() -> {
                    try {
                        if (pingCancelled.get()
                                || gen != pingGeneration.get()) return;
                        final long delay = measurePing(sp.link);
                        if (pingCancelled.get()
                                || gen != pingGeneration.get()) return;
                        if (delay > 0) {
                            synchronized (lock) {
                                if (delay < bestPing[0]) {
                                    bestPing[0] = delay;
                                    bestLink[0] = sp.link;
                                }
                            }
                        }
                        runOnUiThread(() -> {
                            if (gen == pingGeneration.get()
                                    && !pingCancelled.get()) {
                                applyPingResult(sp.link, delay);
                            }
                        });
                    } finally {
                        latch.countDown();
                    }
                });
            }
            try {
                latch.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            pool.shutdown();
            runOnUiThread(() -> {
                if (gen != pingGeneration.get() || pingCancelled.get()) {
                    return; // cancelled; cancelPing already reset UI
                }
                pingRunning = false;
                updatePingUi();
                Store.save(this, profiles); // one batched save
                if (onDone != null) {
                    onDone.accept(bestLink[0], bestPing[0]);
                }
            });
        }, "ping-parallel").start();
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
        toast("تست پینگ شروع شد…");
        // Snapshot copy before the loop (issue 3): background
        // threads never touch the live list.
        runParallelPing(snapshotProfiles(), (best, ms) -> {
            // v5.1: auto-sort by ping, delete no-ping sub configs
            // (manual profiles are never deleted).
            Subscriptions.Pruned pruned =
                    Subscriptions.sortAndPrune(profiles);
            profiles.clear();
            profiles.addAll(pruned.profiles);
            Store.save(this, profiles);
            String sel = Store.selectedLink(this);
            boolean selGone = true;
            for (Profile pp : profiles) {
                if (pp.link != null && pp.link.equals(sel)) {
                    selGone = false; break;
                }
            }
            if (selGone) {
                String b = Subscriptions.bestLink(profiles);
                if (b != null) Store.setSelectedLink(this, b);
            }
            toast(pruned.deletedNoPing > 0
                    ? "تست پینگ تمام شد؛ " + faNum(pruned.deletedNoPing)
                            + " کانفیگ بی‌پینگ حذف و بقیه مرتب شدند"
                    : "تست پینگ تمام شد؛ کانفیگ‌ها مرتب شدند");
            if (tab == 4) showTab(4);
        });
    }

    // ---- v4.5 encrypted profile backup (SAF) ----
    // ProfileBackup.exportProfiles(List) / importProfiles(byte[]):
    // AES-256-GCM with an AndroidKeyStore key, so a backup only
    // restores on this device/install. Import merges by link.

    private void startBackupExport() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/octet-stream");
        i.putExtra(Intent.EXTRA_TITLE, "hex-pro-profiles.hpb");
        try {
            startActivityForResult(i, REQ_BACKUP_EXPORT);
        } catch (Exception e) {
            toast("برنامه‌ای برای ذخیره‌ی فایل پیدا نشد");
        }
    }

    private void startBackupImport() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_BACKUP_IMPORT);
        } catch (Exception e) {
            toast("برنامه‌ای برای باز کردن فایل پیدا نشد");
        }
    }

    private void doBackupExport(Uri uri) {
        new Thread(() -> {
            try {
                byte[] data = ProfileBackup.exportProfiles(
                        new ArrayList<>(profiles));
                try (OutputStream out =
                        getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new Exception("no stream");
                    out.write(data);
                }
                runOnUiThread(() -> toast("پشتیبان رمزگذاری‌شده ذخیره شد ✅"));
            } catch (Exception e) {
                runOnUiThread(() -> toast("ذخیره‌ی پشتیبان ناموفق بود"));
            }
        }, "backup-export").start();
    }

    private void doBackupImport(Uri uri) {
        new Thread(() -> {
            try {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                try (InputStream in =
                        getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new Exception("no stream");
                    byte[] chunk = new byte[8192];
                    int n;
                    while ((n = in.read(chunk)) > 0) {
                        buf.write(chunk, 0, n);
                        if (buf.size() > ProfileBackup.MAX_BLOB_BYTES) {
                            throw new Exception("backup too large");
                        }
                    }
                }
                List<Profile> imported =
                        ProfileBackup.importProfiles(buf.toByteArray());
                runOnUiThread(() -> {
                    // Merge by link; existing profiles win.
                    Set<String> have = new HashSet<>();
                    for (Profile p : profiles) have.add(p.link);
                    int added = 0;
                    for (Profile p : imported) {
                        if (p.link != null && !have.contains(p.link)) {
                            profiles.add(p);
                            have.add(p.link);
                            added++;
                        }
                    }
                    Store.save(this, profiles);
                    toast(I18n.t("پشتیبان بازیابی شد ✅") + " (" + faNum(added) + ")");
                    if (tab == 4) showTab(4);
                });
            } catch (Exception e) {
                runOnUiThread(() -> toast(
                        "بازیابی پشتیبان ناموفق بود؛ فایل معتبر نیست"));
            }
        }, "backup-import").start();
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
                new int[]{Theme.featureTop(), Theme.featureBottom()});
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
            tileBg.setColor(Theme.featureTile());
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
                    Theme.logTxt(), false);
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
            logTv = tv(log, 11, Theme.logTxt(), false);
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
        laDiv.setBackgroundColor(Theme.divider());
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
            toast("تست پینگ پروفایل‌ها و انتخاب بهترین…");
            // Parallel pool of 6 (v4.5); min-ping tracked by link,
            // never by index (issue 3). Cancellable from profiles.
            runParallelPing(snapshotProfiles(), (chosenLink, bestPing) -> {
                // Skip a best profile deleted/edited meanwhile.
                if (chosenLink != null && profileExists(chosenLink)) {
                    Store.setSelectedLink(this, chosenLink);
                    toast("بهترین پروفایل انتخاب شد؛ در حال اتصال…");
                    startConnect("xray", false, false);
                } else {
                    toast("هیچ پروفایلی پاسخ نداد");
                }
            });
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
        if (requestCode == REQ_BACKUP_EXPORT
                && resultCode == RESULT_OK && data != null
                && data.getData() != null) {
            doBackupExport(data.getData());
        } else if (requestCode == REQ_BACKUP_IMPORT
                && resultCode == RESULT_OK && data != null
                && data.getData() != null) {
            doBackupImport(data.getData());
        } else if (requestCode == REQ_FIREFOX) {
            // Sign-in and/or Guardian enrollment returned (v4.8):
            // rebuild the panel so account/activate state is fresh.
            refreshFirefoxPanel();
        } else if (requestCode == REQ_QR && resultCode == RESULT_OK && data != null) {
            importQr(data.getStringExtra(QrScanActivity.EXTRA_QR_TEXT));
        } else if (requestCode == REQ_VPN && resultCode == RESULT_OK) {
            launchService();
        } else if (requestCode == REQ_VPN) {
            pendingScanOverride = null;
            pendingFirefoxLogin = false;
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
        i.putExtra(VpnEngineService.EXTRA_PSIPHON_PROTOCOL,
                psiphonProtocol());
        i.putExtra(VpnEngineService.EXTRA_PSIPHON_WORKERS,
                psiphonWorkers());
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

    /** Soft gray-blue page backdrop (deep navy on dark) with a
     *  pale disc glow up top. */
    static class BgView extends View {
        BgView(Context ctx) { super(ctx); }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth(), h = getHeight();
            Paint bgPaint = new Paint();
            bgPaint.setShader(new LinearGradient(0, 0, 0, h,
                    Theme.bgTop(), BG, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, bgPaint);
            Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
            float cx = w / 2f, cy = h * 0.10f, r = w * 0.85f;
            int glowCol = Theme.accentSoft();
            glow.setShader(new RadialGradient(cx, cy, r,
                    Color.argb(90, Color.red(glowCol),
                            Color.green(glowCol), Color.blue(glowCol)),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP));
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
            paint.setColor(Theme.divider());
            canvas.drawRoundRect(0, 0, w, h, h / 2f, h / 2f, paint);
            paint.setShader(new LinearGradient(w * (1 - frac), 0, w, 0,
                    Theme.gaugeArc(), Theme.gaugeArcEnd(),
                    Shader.TileMode.CLAMP));
            canvas.drawRoundRect(w * (1 - frac), 0, w, h, h / 2f, h / 2f, paint);
            paint.setShader(null);
        }
    }

    /** v4.9 history duration bars (oldest -> newest, LTR time). */
    static class HistoryChartView extends View {
        private final float[] fracs;
        private final int color;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        HistoryChartView(Context ctx, float[] fracs, int color) {
            super(ctx);
            this.fracs = fracs == null ? new float[0] : fracs;
            this.color = color;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Theme.divider());
            canvas.drawRoundRect(0, h - 3f, w, h, 2f, 2f, paint);
            if (fracs.length == 0) return;
            float slot = w / fracs.length;
            float barW = Math.min(slot * 0.55f, 26f);
            for (int i = 0; i < fracs.length; i++) {
                float bh = Math.max(4f, (h - 10f) * fracs[i]);
                float x = slot * i + (slot - barW) / 2f;
                boolean last = i == fracs.length - 1;
                // Navy bars with pale gray-blue alternates; the
                // newest session is teal.
                paint.setShader(null);
                paint.setColor(last ? Theme.teal()
                        : i % 2 == 0 ? color : Theme.chartBarAlt());
                float rad = Math.min(barW / 2f, 5f);
                canvas.drawRoundRect(x, h - bh, x + barW, h - 3f,
                        rad, rad, paint);
            }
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
