package ir.hamid.xrayvpn;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.Locale;

/**
 * Mozilla sign-in in WebView: credentials typed only into Mozilla's
 * own page (2FA supported); WebChannel bridge receives the session
 * as Firefox would. Stored Keystore-wrapped via Store.
 *
 * Hardening: main-frame navigation is limited to Mozilla-owned
 * HTTPS domains, the WebChannel JS is injected only on the exact
 * accounts.firefox.com origin, and the JS bridge only accepts a
 * session while the main frame is on that exact origin. Note the
 * bridge object itself is visible to every frame (Android cannot
 * scope addJavascriptInterface per-origin), so the origin check is
 * on the main-frame URL at message time; navigation confinement is
 * what keeps a foreign page from ever becoming that main frame.
 */
public class FirefoxLoginActivity extends Activity {

    private WebView web;
    private volatile boolean handled = false;
    /** Last main-frame URL seen (page start / history update). */
    private volatile String currentUrl = "";

    /** Mozilla-owned domains the sign-in flow may navigate to. */
    private static boolean isMozillaHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.US);
        return h.equals("firefox.com") || h.endsWith(".firefox.com")
                || h.equals("mozilla.org") || h.endsWith(".mozilla.org")
                || h.equals("mozilla.com") || h.endsWith(".mozilla.com");
    }

    /** Exact origin allowed to hand us a session token. */
    private static boolean isAccountsOrigin(String url) {
        if (url == null) return false;
        Uri u = Uri.parse(url);
        return "https".equalsIgnoreCase(u.getScheme())
                && "accounts.firefox.com".equalsIgnoreCase(u.getHost());
    }

    /** Main-frame navigation policy: Mozilla HTTPS (or about:blank). */
    private static boolean navigationAllowed(String url) {
        if (url == null) return false;
        if ("about:blank".equals(url)) return true;
        Uri u = Uri.parse(url);
        return "https".equalsIgnoreCase(u.getScheme())
                && isMozillaHost(u.getHost());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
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
        web.addJavascriptInterface(new Bridge(), "HexSignIn");
        web.setWebViewClient(new WebViewClient() {
            private void inject(WebView view, String url) {
                // Exact origin, not a substring match: a URL merely
                // containing "accounts.firefox.com" (path/query of
                // another host) must never receive the bridge JS.
                if (isAccountsOrigin(url)) {
                    view.evaluateJavascript(FirefoxAuth.CHANNEL_JS, null);
                }
            }

            @Override public boolean shouldOverrideUrlLoading(
                    WebView v, WebResourceRequest req) {
                // Subframe loads (e.g. captcha) are not main-frame
                // navigation; only confine where the user "is".
                if (!req.isForMainFrame()) return false;
                String url = String.valueOf(req.getUrl());
                if (navigationAllowed(url)) return false;
                // Log scheme+host only: full URLs can carry state/
                // code parameters that must not reach the log.
                Uri u = Uri.parse(url);
                VpnEngineService.logEvent("[firefox:login] blocked navigation to "
                        + u.getScheme() + "://" + u.getHost());
                return true;
            }

            @SuppressWarnings("deprecation")
            @Override public boolean shouldOverrideUrlLoading(
                    WebView v, String url) {
                // Pre-API-24 fallback; on API 24+ the request-based
                // overload above is the one the framework calls.
                return !navigationAllowed(url);
            }

            @Override public void onPageStarted(WebView v, String url,
                    android.graphics.Bitmap favicon) {
                currentUrl = url == null ? "" : url;
                inject(v, url);
            }
            @Override public void onPageFinished(WebView v, String url) {
                currentUrl = url == null ? "" : url;
                inject(v, url);
                // SPA may register its listener after load; re-inject once.
                v.postDelayed(() -> inject(v, v.getUrl()), 1500);
            }
            @Override public void doUpdateVisitedHistory(WebView v, String url,
                    boolean isReload) {
                currentUrl = url == null ? "" : url;
                inject(v, url);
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
        setContentView(web);
        web.loadUrl(FirefoxAuth.signInUrl());
    }

    private class Bridge {
        @JavascriptInterface
        public void postMessage(String json) {
            try {
                // Origin check: only accept a session while the main
                // frame is on the exact Mozilla accounts origin.
                // Any other page/frame that reaches this bridge (it
                // is exposed WebView-wide) is ignored.
                if (!isAccountsOrigin(currentUrl)) {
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
                                Toast.makeText(FirefoxLoginActivity.this,
                                        I18n.t("ورود موزیلا انجام شد ✅"),
                                        Toast.LENGTH_LONG).show();
                                setResult(RESULT_OK);
                                finish();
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
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
