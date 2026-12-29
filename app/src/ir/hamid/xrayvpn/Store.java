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
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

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

    // Stable profile identity (issue 10): selection keyed by link, not
    // index, so deleting another profile never shifts the selection.
    public static String selectedLink(Context ctx) {
        return prefs(ctx).getString("selected_link", "");
    }

    public static void setSelectedLink(Context ctx, String link) {
        prefs(ctx).edit().putString("selected_link", link == null ? "" : link).apply();
    }

    // ---- Firefox country / last error, unified in Store (issues 5,6) ----
    // v3.1/3.2 bug: panel wrote hamid_vpn_pro, service read hamid_xray.
    // Canonical file is hamid_xray; migrate the panel's old value once.
    private static SharedPreferences legacyPrefs(Context ctx) {
        return ctx.getSharedPreferences("hamid_vpn_pro", Context.MODE_PRIVATE);
    }

    public static String firefoxCountry(Context ctx) {
        String v = prefs(ctx).getString("firefox_country", null);
        if (v == null) {
            v = legacyPrefs(ctx).getString("firefox_country", "");
            if (!v.isEmpty()) setFirefoxCountry(ctx, v);
        }
        return v;
    }

    public static void setFirefoxCountry(Context ctx, String country) {
        prefs(ctx).edit().putString("firefox_country",
                country == null ? "" : country).apply();
    }

    public static String firefoxLastError(Context ctx) {
        String v = prefs(ctx).getString("firefox_last_error", null);
        if (v == null) {
            v = legacyPrefs(ctx).getString("firefox_last_error", "");
            if (!v.isEmpty()) setFirefoxLastError(ctx, v);
        }
        return v;
    }

    public static void setFirefoxLastError(Context ctx, String error) {
        if (error == null || error.isEmpty()) {
            prefs(ctx).edit().remove("firefox_last_error").apply();
        } else {
            prefs(ctx).edit().putString("firefox_last_error", error).apply();
        }
    }

    public static void clearFirefoxLastError(Context ctx) {
        setFirefoxLastError(ctx, "");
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

    // ---- Firefox session token, Keystore-wrapped (v3.1) ----
    private static SecretKey firefoxKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias("hex_firefox")) {
            KeyGenerator kg = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            kg.init(new KeyGenParameterSpec.Builder("hex_firefox",
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build());
            return kg.generateKey();
        }
        return (SecretKey) ks.getKey("hex_firefox", null);
    }

    /** Returns true only if the session was stored and reads back (issue 7). */
    public static boolean saveFirefoxSession(Context ctx, String token, String email) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, firefoxKey());
            byte[] enc = c.doFinal(token.getBytes("UTF-8"));
            prefs(ctx).edit()
                    .putString("firefox_session_enc",
                            Base64.encodeToString(enc, Base64.NO_WRAP))
                    .putString("firefox_session_iv",
                            Base64.encodeToString(c.getIV(), Base64.NO_WRAP))
                    .putString("firefox_email", email == null ? "" : email)
                    .commit();
            return token != null && token.equals(firefoxSession(ctx));
        } catch (Exception e) {
            return false;
        }
    }

    public static String firefoxSession(Context ctx) {
        try {
            String enc = prefs(ctx).getString("firefox_session_enc", "");
            String iv = prefs(ctx).getString("firefox_session_iv", "");
            if (enc.isEmpty() || iv.isEmpty()) return "";
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, firefoxKey(),
                    new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
            return new String(c.doFinal(Base64.decode(enc, Base64.NO_WRAP)), "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    public static String firefoxEmail(Context ctx) {
        return prefs(ctx).getString("firefox_email", "");
    }

    public static void clearFirefoxSession(Context ctx) {
        prefs(ctx).edit().remove("firefox_session_enc")
                .remove("firefox_session_iv").remove("firefox_email").apply();
    }
}
