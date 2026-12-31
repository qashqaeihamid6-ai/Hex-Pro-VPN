package ir.hamid.xrayvpn;

import android.app.Application;
import android.util.Log;

import go.Seq;
import libv2ray.Libv2ray;

public class App extends Application {
    private static boolean coreEnvReady = false;

    @Override
    public void onCreate() {
        super.onCreate();
        // v4.5: canonical prefs (hamid_xray) — migrate the legacy
        // hamid_vpn_pro Firefox/language keys once, deleting the old
        // copies so no stale value can return, then read the
        // language (default Persian) through Store before any
        // UI/service string is produced.
        Store.migrateLegacyPrefs(this);
        I18n.EN = "en".equals(Store.language(this));
        Theme.init(this);
        // SOCKS inbound auth (v4.5): let our own HttpURLConnection
        // SOCKS clients answer the loopback challenge. Scoped to
        // 127.0.0.1:ConfigBuilder.SOCKS_PORT only (see ChainAuth).
        ChainAuth.installAuthenticator();
        initCore(this);
    }

    public static synchronized void initCore(android.content.Context ctx) {
        if (coreEnvReady) return;
        try {
            Seq.setContext(ctx.getApplicationContext());
            String path = ctx.getFilesDir().getAbsolutePath();
            Libv2ray.initCoreEnv(path, "");
            coreEnvReady = true;
            Log.i("HamidXray", "Xray core env ready: " + Libv2ray.checkVersionX());
        } catch (Throwable t) {
            Log.e("HamidXray", "initCore failed", t);
        }
    }

    public static String coreVersion() {
        try {
            return Libv2ray.checkVersionX();
        } catch (Throwable t) {
            return "";
        }
    }
}
