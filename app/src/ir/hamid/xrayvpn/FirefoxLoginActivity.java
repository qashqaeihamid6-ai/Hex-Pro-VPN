package ir.hamid.xrayvpn;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import androidx.webkit.ProxyConfig;
import androidx.webkit.ProxyController;
import androidx.webkit.WebViewFeature;

import java.util.concurrent.Executor;

/**
 * Mozilla sign-in in WebView: credentials typed only into Mozilla's
 * (or Google's) own page (2FA supported); WebChannel bridge
 * receives the session as Firefox would. Stored Keystore-wrapped
 * via Store.
 *
 * Hardening (FirefoxLoginPolicy, JVM-tested):
 *  - Main-frame navigation: HTTPS to Mozilla hosts, plus
 *    accounts.google.com for Mozilla's "Continue with Google"
 *    OAuth leg (v4.3; v3.4's Mozilla-only confinement silently
 *    swallowed that button).
 *  - The WebChannel JS is injected only on the exact
 *    accounts.firefox.com origin, and the bridge only accepts a
 *    session while that origin is the main frame.
 *  - While a Google page is the main frame the bridge object is
 *    removed from the WebView entirely, so no Google page can see
 *    or call it; it is re-added when navigation returns to the
 *    Mozilla accounts origin.
 *  - v4.4 region gate: Mozilla restricts account creation /
 *    Firefox VPN for Iranian IPs, and this app is excluded from
 *    its own TUN, so a direct WebView presented the real IP even
 *    while connected. When an engine is up, the WebView is
 *    pointed at the chain's loopback HTTP inbound
 *    (FirefoxLoginRoute) so Mozilla sees the engine exit; the
 *    override is cleared when this screen closes. MainActivity
 *    offers one-tap smart connect first when no engine is up.
 *  - v4.8 Guardian enrollment: sign-in alone does not make the
 *    account a Firefox VPN (Guardian) proxy user — fetchPass
 *    returned HTTP 403 for new accounts because the app never
 *    enrolled. After the session is captured (and in enroll-only
 *    mode for already-signed-in accounts), this same WebView —
 *    FxA cookies shared — loads FirefoxAuth.enrollUrl(); the
 *    /oauth/success / /api/v1/fpn/error redirect settles it
 *    (FirefoxAuth.parseEnrollResult, JVM-tested; the success
 *    code value is never logged). 45 s timeout finishes with an
 *    honest warning. The bridge is detached on vpn.mozilla.org.
 *  - Google may still refuse OAuth in an embedded WebView
 *    (disallowed_useragent). When that page is detected, an honest
 *    fallback panel offers: open Mozilla sign-in in the system
 *    browser, go back to email sign-in here, or close and paste a
 *    session token in the Firefox tab (advanced).
 */
public class FirefoxLoginActivity extends Activity {

    /** Enroll-only mode: skip sign-in, load the Guardian
     *  enrollment URL directly (FxA cookies may persist from the
     *  earlier sign-in in this WebView profile). */
    public static final String EXTRA_ENROLL_ONLY = "enroll_only";

    private WebView web;
    private boolean enrollOnly = false;
    private volatile boolean enrollPhase = false;
    private volatile boolean enrollDone = false;
    private volatile boolean enrollInterrupted = false;
    private volatile boolean sessionCaptured = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable enrollTimeout = () -> {
        if (enrollDone || isFinishing()) return;
        enrollDone = true;
        VpnEngineService.logEvent("[firefox:guardian] enroll timeout");
        Toast.makeText(this, I18n.t(
                "فعال‌سازی VPN فایرفاکس کامل نشد؛ از تب فایرفاکس دوباره تلاش کن"),
                Toast.LENGTH_LONG).show();
        // Session already saved (normal flow): sign-in itself
        // succeeded, enrollment can be retried from the tab.
        setResult(sessionCaptured ? RESULT_OK : RESULT_CANCELED);
        finish();
    };
    private LinearLayout fallback;
    private volatile boolean handled = false;
    private volatile boolean bridgeAttached = false;
    private volatile boolean fallbackShown = false;
    /** Last main-frame URL seen (page start / history update). */
    private volatile String currentUrl = "";
    private boolean proxyOverrideSet = false;

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void attachBridge() {
        if (!bridgeAttached) {
            web.addJavascriptInterface(new Bridge(), "HexSignIn");
            bridgeAttached = true;
        }
    }

    private void detachBridge() {
        if (bridgeAttached) {
            // Takes effect for pages loaded after this call; we call
            // it in shouldOverrideUrlLoading, before the Google page
            // loads, so that page never sees the bridge object.
            web.removeJavascriptInterface("HexSignIn");
            bridgeAttached = false;
        }
    }

    /** Keep bridge exposure in sync with where the user is:
     *  attached only on the accounts origin; detached on Google
     *  and on vpn.mozilla.org (Guardian enrollment leg). */
    private void syncBridge(String url) {
        if (FirefoxLoginPolicy.isGoogleOAuthUrl(url)
                || FirefoxLoginPolicy.isGuardianOrigin(url)) {
            detachBridge();
        } else if (FirefoxLoginPolicy.isAccountsOrigin(url)) {
            attachBridge();
        }
    }

    /** Start Guardian enrollment in this WebView (UI thread).
     *  force restarts it after an interruption (Google fallback
     *  detour during enroll-only re-auth). */
    private void startEnroll(boolean force) {
        if (enrollPhase && !force) return;
        enrollPhase = true;
        enrollDone = false;
        detachBridge();
        VpnEngineService.logEvent("[firefox:guardian] enroll start"
                + (enrollOnly ? " (enroll-only)" : ""));
        handler.removeCallbacks(enrollTimeout);
        handler.postDelayed(enrollTimeout, 45000);
        web.loadUrl(FirefoxAuth.enrollUrl());
    }

    /** Settle enrollment from a main-frame URL, if it is the
     *  success/error redirect. No code value is ever logged. */
    private void checkEnroll(String url) {
        if (!enrollPhase || enrollDone || url == null) return;
        FirefoxAuth.EnrollResult r = FirefoxAuth.parseEnrollResult(url);
        if (r.status == FirefoxAuth.ENROLL_PENDING) return;
        enrollDone = true;
        handler.removeCallbacks(enrollTimeout);
        try { CookieManager.getInstance().flush(); } catch (Exception ignored) {}
        if (r.status == FirefoxAuth.ENROLL_OK) {
            Store.setFirefoxEnrolled(this, true);
            VpnEngineService.logEvent("[firefox:guardian] enroll ok");
            Toast.makeText(this, I18n.t("VPN فایرفاکس فعال شد ✅"),
                    Toast.LENGTH_LONG).show();
            setResult(RESULT_OK);
        } else {
            VpnEngineService.logEvent(
                    "[firefox:guardian] enroll error: " + r.error);
            Toast.makeText(this, I18n.t(
                    "فعال‌سازی VPN فایرفاکس ناموفق بود؛ دوباره تلاش کن")
                    + " (" + r.error + ")", Toast.LENGTH_LONG).show();
            setResult(sessionCaptured ? RESULT_OK : RESULT_CANCELED);
        }
        finish();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FrameLayout root = new FrameLayout(this);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        // The sign-in page needs none of these; keep the bridge's
        // blast radius small if a page is ever compromised.
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.getSettings().setAllowFileAccessFromFileURLs(false);
        web.getSettings().setAllowUniversalAccessFromFileURLs(false);
        web.getSettings().setMixedContentMode(
                WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.getSettings().setUserAgentString(
                "Mozilla/5.0 (Android 14; Mobile; rv:140.0) Gecko/140.0 Firefox/140.0");
        enrollOnly = getIntent() != null && getIntent()
                .getBooleanExtra(EXTRA_ENROLL_ONLY, false);
        // Enroll-only starts on vpn.mozilla.org: no bridge there;
        // syncBridge attaches it if the flow lands on accounts.
        if (!enrollOnly) attachBridge();
        web.setWebViewClient(new WebViewClient() {
            private void inject(WebView view, String url) {
                // Exact origin, not a substring match: a URL merely
                // containing "accounts.firefox.com" (path/query of
                // another host) must never receive the bridge JS.
                if (FirefoxLoginPolicy.bridgeAllowed(url)) {
                    view.evaluateJavascript(FirefoxAuth.CHANNEL_JS, null);
                }
            }

            @Override public boolean shouldOverrideUrlLoading(
                    WebView v, WebResourceRequest req) {
                // Subframe loads (e.g. captcha) are not main-frame
                // navigation; only confine where the user "is".
                if (!req.isForMainFrame()) return false;
                String url = String.valueOf(req.getUrl());
                if (FirefoxLoginPolicy.navigationAllowed(url)) {
                    syncBridge(url);
                    return false;
                }
                // Log scheme+host only: full URLs can carry state/
                // code parameters that must not reach the log.
                VpnEngineService.logEvent("[firefox:login] blocked navigation to "
                        + FirefoxLoginPolicy.schemeOf(url) + "://"
                        + FirefoxLoginPolicy.hostOf(url));
                return true;
            }

            @SuppressWarnings("deprecation")
            @Override public boolean shouldOverrideUrlLoading(
                    WebView v, String url) {
                // Pre-API-24 fallback; on API 24+ the request-based
                // overload above is the one the framework calls.
                if (FirefoxLoginPolicy.navigationAllowed(url)) {
                    syncBridge(url);
                    return false;
                }
                return true;
            }

            @Override public void onPageStarted(WebView v, String url,
                    android.graphics.Bitmap favicon) {
                currentUrl = url == null ? "" : url;
                syncBridge(currentUrl);
                checkEnroll(url);
                if (!enrollDone) inject(v, url);
            }
            @Override public void onPageFinished(WebView v, String url) {
                currentUrl = url == null ? "" : url;
                syncBridge(currentUrl);
                checkEnroll(url);
                if (enrollDone) return;
                inject(v, url);
                // SPA may register its listener after load; re-inject once.
                v.postDelayed(() -> inject(v, v.getUrl()), 1500);
                if (FirefoxLoginPolicy.isGoogleOAuthUrl(url)
                        && !fallbackShown) {
                    // Google's embedded-WebView refusal renders as a
                    // normal page; read a short visible-text sample
                    // (no bridge involved) to detect it honestly.
                    v.evaluateJavascript(
                            "(document.body?document.body.innerText:'')"
                                    + ".slice(0,4000)",
                            value -> {
                                String text = value == null ? "" : value;
                                if (FirefoxLoginPolicy.looksLikeGoogleBlock(
                                        v.getUrl(), text)) {
                                    showGoogleFallback();
                                }
                            });
                }
            }
            @Override public void doUpdateVisitedHistory(WebView v, String url,
                    boolean isReload) {
                currentUrl = url == null ? "" : url;
                syncBridge(currentUrl);
                checkEnroll(url);
                if (!enrollDone) inject(v, url);
            }
            @Override public void onReceivedSslError(WebView v,
                    android.webkit.SslErrorHandler handler,
                    android.net.http.SslError error) {
                // Never proceed past a certificate error on a page
                // where the user types their Mozilla password.
                VpnEngineService.logEvent("[firefox:login] TLS error, blocked: "
                        + error.getPrimaryError());
                handler.cancel();
            }
            @Override public void onReceivedError(WebView v,
                    android.webkit.WebResourceRequest req,
                    android.webkit.WebResourceError err) {
                if (req.isForMainFrame()) {
                    VpnEngineService.logEvent("[firefox:login] page error "
                            + err.getErrorCode() + " " + err.getDescription());
                }
            }
        });
        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        fallback = buildFallback();
        fallback.setVisibility(View.GONE);
        root.addView(fallback, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        setContentView(root);
        loadInitial();
    }

    /**
     * Load Mozilla sign-in (or, enroll-only, the Guardian
     * enrollment URL), proxied through the connected engine when
     * possible so Mozilla does not region-block the phone's real
     * IP (v4.4/v4.6 behavior; v4.7's internal DE route is gone).
     * Direct load only when no engine is up (the user chose to
     * continue anyway) or the WebView provider cannot take a
     * proxy override — both logged honestly.
     */
    private void loadInitial() {
        final String url = enrollOnly
                ? FirefoxAuth.enrollUrl() : FirefoxAuth.signInUrl();
        boolean supported = false;
        try {
            supported = WebViewFeature.isFeatureSupported(
                    WebViewFeature.PROXY_OVERRIDE);
        } catch (Exception ignored) {}
        final boolean sup = supported;
        new Thread(() -> {
            boolean listening = VpnEngineService.running
                    && VpnEngineService.socksListening(ConfigBuilder.SOCKS_PORT);
            int route = FirefoxLoginRoute.decide(
                    VpnEngineService.running, listening, sup);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (route == FirefoxLoginRoute.PROXIED) {
                    try {
                        ProxyConfig cfg = new ProxyConfig.Builder()
                                .addProxyRule(FirefoxLoginRoute.proxyRule())
                                .build();
                        Executor main = r -> runOnUiThread(r);
                        ProxyController.getInstance().setProxyOverride(
                                cfg, main, () -> {
                                    proxyOverrideSet = true;
                                    VpnEngineService.logEvent(
                                            "[firefox:login] "
                                            + (enrollOnly ? "enroll" : "sign-in")
                                            + " routed through connected engine ("
                                            + FirefoxLoginRoute.proxyRule()
                                            + " exit=" + VpnEngineService.exitLoc + ")");
                                    if (!enrollOnly) {
                                        Toast.makeText(this, I18n.t(
                                                "ورود موزیلا از مسیر موتور وصل‌شده باز شد"),
                                                Toast.LENGTH_SHORT).show();
                                    }
                                    loadInitialUrl(url);
                                });
                        return;
                    } catch (Exception e) {
                        VpnEngineService.logEvent(
                                "[firefox:login] proxy override failed: " + e);
                    }
                }
                if (route == FirefoxLoginRoute.DIRECT_UNSUPPORTED) {
                    VpnEngineService.logEvent(
                            "[firefox:login] WebView proxy override unsupported; direct load, Mozilla may region-block");
                    if (!enrollOnly) {
                        Toast.makeText(this, I18n.t(
                                "این مرورگر داخلی پروکسی نمی‌گیرد؛ موزیلا ممکن است ساخت حساب را مسدود کند"),
                                Toast.LENGTH_LONG).show();
                    }
                } else {
                    VpnEngineService.logEvent(
                            "[firefox:login] no engine up; direct load, Mozilla may region-block account creation");
                }
                loadInitialUrl(url);
            });
        }, "firefox-login-route").start();
    }

    private void loadInitialUrl(String url) {
        if (enrollOnly) {
            Toast.makeText(this, I18n.t("در حال فعال‌سازی VPN فایرفاکس…"),
                    Toast.LENGTH_SHORT).show();
            startEnroll(false);
        } else {
            web.loadUrl(url);
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(enrollTimeout);
        try { CookieManager.getInstance().flush(); } catch (Exception ignored) {}
        if (proxyOverrideSet) {
            try {
                Executor main = r -> runOnUiThread(r);
                ProxyController.getInstance()
                        .clearProxyOverride(main, () -> {});
            } catch (Exception ignored) {}
            proxyOverrideSet = false;
        }
        if (web != null) web.destroy();
        super.onDestroy();
    }

    private TextView label(String fa, int sp, String color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(I18n.t(fa));
        t.setTextSize(sp);
        t.setTextColor(Color.parseColor(color));
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setLayoutDirection(I18n.EN
                ? View.LAYOUT_DIRECTION_LTR : View.LAYOUT_DIRECTION_RTL);
        return t;
    }

    private TextView action(String fa, boolean primary, View.OnClickListener cb) {
        TextView t = label(fa, 14, primary ? "#FFFFFF" : "#B99AFF", true);
        t.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(Color.parseColor(primary ? "#7746E3" : "#1B1B2D"));
        if (!primary) bg.setStroke(Math.max(1, dp(1)),
                Color.parseColor("#409061FF"));
        t.setBackground(bg);
        t.setPadding(dp(14), dp(13), dp(14), dp(13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        t.setLayoutParams(lp);
        t.setOnClickListener(cb);
        return t;
    }

    /** Honest panel shown when Google blocks the embedded WebView. */
    private LinearLayout buildFallback() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(I18n.EN
                ? View.LAYOUT_DIRECTION_LTR : View.LAYOUT_DIRECTION_RTL);
        box.setPadding(dp(20), dp(18), dp(20), dp(20));
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable
                                .Orientation.TL_BR,
                        new int[]{Color.parseColor("#1B1B2D"),
                                Color.parseColor("#10111E")});
        bg.setCornerRadii(new float[]{dp(24), dp(24), dp(24), dp(24),
                0, 0, 0, 0});
        bg.setStroke(Math.max(1, dp(1)), Color.parseColor("#20FFFFFF"));
        box.setBackground(bg);
        box.addView(label("گوگل ورود داخل اپ را مسدود کرد", 16,
                "#F5F5FA", true));
        TextView body = label(
                "گوگل طبق سیاست امنیتی‌اش اجازه‌ی ورود با حساب گوگل "
                + "داخل مرورگر داخلی اپ‌ها را نمی‌دهد. دو راه داری: "
                + "با ایمیل و رمز موزیلا همین‌جا وارد شو، یا ورود "
                + "موزیلا را در مرورگر گوشی باز کن و بعد توکن نشست را "
                + "در تب فایرفاکس بچسبان (پیشرفته).",
                13, "#989DB5", false);
        body.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(8);
        body.setLayoutParams(blp);
        box.addView(body);
        box.addView(action("باز کردن ورود موزیلا در مرورگر گوشی", true, v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse(FirefoxAuth.signInUrl())));
            } catch (Exception e) {
                Toast.makeText(this,
                        I18n.t("مرورگری روی گوشی پیدا نشد"),
                        Toast.LENGTH_LONG).show();
            }
        }));
        box.addView(action("برگشت به ورود با ایمیل همین‌جا", false, v -> {
            fallbackShown = false;
            fallback.setVisibility(View.GONE);
            // Enroll-only re-auth detour: enrollment restarts once
            // the session is captured again (bridge handler).
            if (enrollOnly) enrollInterrupted = true;
            attachBridge();
            web.loadUrl(FirefoxAuth.signInUrl());
        }));
        box.addView(action("بستن و چسباندن توکن در تب فایرفاکس", false,
                v -> finish()));
        return box;
    }

    private void showGoogleFallback() {
        if (fallbackShown) return;
        fallbackShown = true;
        VpnEngineService.logEvent(
                "[firefox:login] Google blocked embedded WebView "
                        + "(disallowed_useragent); fallback shown");
        runOnUiThread(() -> fallback.setVisibility(View.VISIBLE));
    }

    private class Bridge {
        @JavascriptInterface
        public void postMessage(String json) {
            try {
                // Origin check: only accept a session while the main
                // frame is on the exact Mozilla accounts origin.
                // Any other page/frame that reaches this bridge (it
                // is exposed WebView-wide while attached) is ignored.
                if (!FirefoxLoginPolicy.bridgeAllowed(currentUrl)) {
                    VpnEngineService.logEvent(
                            "[firefox:login] bridge message from non-accounts origin ignored");
                    return;
                }
                if (json == null || json.length() > 8192) return;
                JSONObject o = new JSONObject(json);
                if ("login".equals(o.optString("t")) && !handled) {
                    String token = o.optString("sessionToken", "");
                    if (FirefoxAuth.isSessionToken(token)) {
                        handled = true;
                        // Success only if the save reports true AND
                        // the session reads back (issue 7).
                        boolean saved = Store.saveFirefoxSession(
                                FirefoxLoginActivity.this,
                                token, o.optString("email", ""));
                        boolean ok = saved && token.equals(
                                Store.firefoxSession(FirefoxLoginActivity.this));
                        VpnEngineService.logEvent(ok
                                ? "[firefox:login] session captured and verified"
                                : "[firefox:login] session save failed");
                        runOnUiThread(() -> {
                            if (ok) {
                                sessionCaptured = true;
                                try {
                                    CookieManager.getInstance().flush();
                                } catch (Exception ignored) {}
                                if (!enrollPhase || enrollInterrupted) {
                                    // v4.8: enroll with Guardian in
                                    // this same WebView (cookies
                                    // shared) before finishing, or
                                    // fetchPass stays 403. Restart
                                    // after a fallback detour.
                                    boolean restart = enrollInterrupted;
                                    enrollInterrupted = false;
                                    Toast.makeText(FirefoxLoginActivity.this,
                                            I18n.t("ورود موزیلا انجام شد؛ در حال فعال‌سازی VPN فایرفاکس…"),
                                            Toast.LENGTH_LONG).show();
                                    startEnroll(restart);
                                }
                                // else: enroll-only re-auth captured
                                // mid-OAuth; let that flow settle
                                // enrollment on its own redirect.
                            } else {
                                // Stay on the sign-in page for a retry;
                                // never claim success.
                                handled = false;
                                Toast.makeText(FirefoxLoginActivity.this,
                                        I18n.t("ورود موزیلا ذخیره نشد؛ دوباره تلاش کن"),
                                        Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }
            } catch (Exception ignored) {}
        }
    }

    @Override
    public void onBackPressed() {
        if (fallback != null && fallback.getVisibility() == View.VISIBLE) {
            fallbackShown = false;
            fallback.setVisibility(View.GONE);
        } else if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
