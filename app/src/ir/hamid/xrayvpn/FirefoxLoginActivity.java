package ir.hamid.xrayvpn;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONObject;

/**
 * Mozilla sign-in in WebView: credentials typed only into Mozilla's
 * own page (2FA supported); WebChannel bridge receives the session
 * as Firefox would. Stored Keystore-wrapped via Store.
 */
public class FirefoxLoginActivity extends Activity {

    private WebView web;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setUserAgentString(
                "Mozilla/5.0 (Android 14; Mobile; rv:140.0) Gecko/140.0 Firefox/140.0");
        web.addJavascriptInterface(new Bridge(), "HexSignIn");
        web.setWebViewClient(new WebViewClient() {
            private void inject(WebView view, String url) {
                if (url != null && url.contains("accounts.firefox.com")) {
                    view.evaluateJavascript(FirefoxAuth.CHANNEL_JS, null);
                }
            }
            @Override public void onPageStarted(WebView v, String url,
                    android.graphics.Bitmap favicon) { inject(v, url); }
            @Override public void onPageFinished(WebView v, String url) {
                inject(v, url);
                // SPA may register its listener after load; re-inject once.
                v.postDelayed(() -> inject(v, v.getUrl()), 1500);
            }
            @Override public void doUpdateVisitedHistory(WebView v, String url,
                    boolean isReload) { inject(v, url); }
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
                JSONObject o = new JSONObject(json);
                if ("login".equals(o.optString("t"))) {
                    String token = o.optString("sessionToken", "");
                    if (FirefoxAuth.isSessionToken(token)) {
                        VpnEngineService.logEvent("[firefox:login] session captured");
                        Store.saveFirefoxSession(FirefoxLoginActivity.this,
                                token, o.optString("email", ""));
                        runOnUiThread(() -> {
                            Toast.makeText(FirefoxLoginActivity.this,
                                    I18n.t("ورود موزیلا انجام شد ✅"),
                                    Toast.LENGTH_LONG).show();
                            finish();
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
