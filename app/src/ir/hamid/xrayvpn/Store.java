package ir.hamid.xrayvpn;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class Store {
    private static final String PREF = "hamid_xray";
    private static final String KEY_PROFILES = "profiles";
    private static final String KEY_SELECTED = "selected";

    public static List<Profile> load(Context ctx) {
        List<Profile> out = new ArrayList<>();
        try {
            String raw = prefs(ctx).getString(KEY_PROFILES, "[]");
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new Profile(o.optString("name"), o.optString("link"), o.optLong("ping", -1)));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static void save(Context ctx, List<Profile> profiles) {
        try {
            JSONArray arr = new JSONArray();
            for (Profile p : profiles) {
                JSONObject o = new JSONObject();
                o.put("name", p.name);
                o.put("link", p.link);
                o.put("ping", p.ping);
                arr.put(o);
            }
            prefs(ctx).edit().putString(KEY_PROFILES, arr.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    public static int selected(Context ctx) {
        return prefs(ctx).getInt(KEY_SELECTED, 0);
    }

    public static void setSelected(Context ctx, int idx) {
        prefs(ctx).edit().putInt(KEY_SELECTED, idx).apply();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    // ---- per-network last-successful engine (v2.6) ----
    // Wi-Fi and mobile data behave very differently under filtering
    // (all engines work on Wi-Fi; only Psiphon paths on Irancell), so
    // auto remembers what last connected on each network type.

    public static String lastOkEngine(Context ctx, String netKey) {
        return prefs(ctx).getString("last_ok_engine_" + netKey, "");
    }

    public static String lastOkEndpoint(Context ctx, String netKey) {
        return prefs(ctx).getString("last_ok_endpoint_" + netKey, "");
    }

    public static void saveLastOk(Context ctx, String netKey, String engine,
                                  String endpoint) {
        if (engine == null || engine.isEmpty()) return;
        prefs(ctx).edit()
                .putString("last_ok_engine_" + netKey, engine)
                .putString("last_ok_endpoint_" + netKey,
                        endpoint == null ? "" : endpoint)
                .putLong("last_ok_at_" + netKey, System.currentTimeMillis())
                .apply();
    }

    /**
     * Current underlying network type: "wifi" | "mobile" | "fixed" |
     * "other". Looks past a VPN transport (another app's tunnel, or
     * ours during a reconnect) to the real bearer.
     */
    public static String networkKey(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return "other";
            String found = keyOf(cm, cm.getActiveNetwork());
            if (found != null) return found;
            for (Network n : cm.getAllNetworks()) {
                found = keyOf(cm, n);
                if (found != null) return found;
            }
        } catch (Exception ignored) {
        }
        return "other";
    }

    private static String keyOf(ConnectivityManager cm, Network n) {
        if (n == null) return null;
        NetworkCapabilities caps = cm.getNetworkCapabilities(n);
        if (caps == null) return null;
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "wifi";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "mobile";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "fixed";
        return null; // VPN/other transports: keep looking for the bearer
    }
}
