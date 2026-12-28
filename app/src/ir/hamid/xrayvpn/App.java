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
