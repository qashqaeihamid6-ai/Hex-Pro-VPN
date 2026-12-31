package ir.hamid.xrayvpn;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public class Store {
    private static final String TAG = "HamidXray";
    /** Canonical prefs file for everything Store owns (v4.5). */
    private static final String PREF = "hamid_xray";
    /**
     * Pre-v3.3 panel file. Only the keys in LEGACY_KEYS are migrated
     * out of it (Firefox country/last-error/session/email, language);
     * other keys other code still keeps there (engine, scan,
     * psiphon_region, pro_mode, …) are not Store's to move or delete.
     */
    private static final String LEGACY_PREF = "hamid_vpn_pro";
    private static final String[] LEGACY_KEYS = {
            "firefox_country", "firefox_last_error", "firefox_email",
            "firefox_session_enc", "firefox_session_iv", "lang",
    };
    private static final String KEY_PROFILES = "profiles";
    private static final String KEY_SELECTED = "selected";
    private static final String KEY_SELECTED_LINK = "selected_link";

    // Last Store failure, for diagnostics/UI instead of silent loss
    // (v4.5): every catch below logs and records here.
    private static volatile String lastError = "";

    public static String lastError() {
        return lastError;
    }

    public static void clearLastError() {
        lastError = "";
    }

    private static void recordError(String op, Exception e) {
        lastError = op + ": " + e;
        Log.e(TAG, "Store." + op + " failed", e);
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    private static SharedPreferences legacyPrefs(Context ctx) {
        return ctx.getSharedPreferences(LEGACY_PREF, Context.MODE_PRIVATE);
    }

    /**
     * One-time migration of LEGACY_KEYS from hamid_vpn_pro into the
     * canonical hamid_xray (v4.5). Canonical wins when both exist;
     * the legacy key is deleted either way, so a stale legacy value
     * can never resurrect after the canonical one is cleared/changed
     * (the v3.1/3.2 split-brain bug). Idempotent and cheap: after the
     * first run the legacy file simply has none of these keys.
     * Called from App.onCreate and defensively from the getters.
     */
    public static synchronized void migrateLegacyPrefs(Context ctx) {
        try {
            SharedPreferences legacy = legacyPrefs(ctx);
            SharedPreferences canonical = prefs(ctx);
            SharedPreferences.Editor legacyEdit = null;
            SharedPreferences.Editor canonicalEdit = null;
            for (String key : LEGACY_KEYS) {
                if (!legacy.contains(key)) continue;
                if (!canonical.contains(key)) {
                    try {
                        String v = legacy.getString(key, null);
                        if (v != null) {
                            if (canonicalEdit == null) {
                                canonicalEdit = canonical.edit();
                            }
                            canonicalEdit.putString(key, v);
                        }
                    } catch (ClassCastException e) {
                        recordError("migrateLegacyPrefs(" + key + ")", e);
                    }
                }
                if (legacyEdit == null) legacyEdit = legacy.edit();
                legacyEdit.remove(key);
            }
            if (canonicalEdit != null) canonicalEdit.apply();
            if (legacyEdit != null) legacyEdit.apply();
        } catch (Exception e) {
            recordError("migrateLegacyPrefs", e);
        }
    }

    /** Remove a key from the legacy file too (setter hygiene). */
    private static void removeLegacy(Context ctx, String key) {
        try {
            SharedPreferences legacy = legacyPrefs(ctx);
            if (legacy.contains(key)) legacy.edit().remove(key).apply();
        } catch (Exception e) {
            recordError("removeLegacy(" + key + ")", e);
        }
    }

    // ---- profiles ----

    public static List<Profile> load(Context ctx) {
        List<Profile> out = new ArrayList<>();
        String raw;
        try {
            raw = prefs(ctx).getString(KEY_PROFILES, "[]");
        } catch (Exception e) {
            recordError("load", e);
            return out;
        }
        try {
            JSONArray arr = new JSONArray(raw == null ? "[]" : raw);
            for (int i = 0; i < arr.length(); i++) {
                try {
                    JSONObject o = arr.getJSONObject(i);
                    Profile prof = new Profile(o.optString("name"),
                            o.optString("link"), o.optLong("ping", -1));
                    prof.source = o.optString("source", "");
                    out.add(prof);
                } catch (Exception e) {
                    // One corrupt entry must not lose the whole list.
                    recordError("load(entry " + i + ")", e);
                }
            }
        } catch (Exception e) {
            recordError("load", e);
        }
        return out;
    }

    public static void save(Context ctx, List<Profile> profiles) {
        try {
            JSONArray arr = new JSONArray();
            if (profiles != null) {
                for (Profile p : profiles) {
                    if (p == null) continue;
                    JSONObject o = new JSONObject();
                    o.put("name", p.name == null ? "" : p.name);
                    o.put("link", p.link == null ? "" : p.link);
                    o.put("ping", p.ping);
                    o.put("source", p.source == null ? "" : p.source);
                    arr.put(o);
                }
            }
            prefs(ctx).edit().putString(KEY_PROFILES, arr.toString()).apply();
        } catch (Exception e) {
            recordError("save", e);
        }
    }

    // ---- selection: selected_link is the single source of truth ----
    // (issue 10: keyed by link, so deleting another profile never
    // shifts the selection). The legacy index is kept in sync only
    // as a fallback for the one-time index->link migration.

    public static String selectedLink(Context ctx) {
        return prefs(ctx).getString(KEY_SELECTED_LINK, "");
    }

    public static void setSelectedLink(Context ctx, String link) {
        String value = link == null ? "" : link;
        SharedPreferences.Editor edit = prefs(ctx).edit()
                .putString(KEY_SELECTED_LINK, value);
        int idx = indexOfLink(load(ctx), value);
        if (idx >= 0) edit.putInt(KEY_SELECTED, idx);
        edit.apply();
    }

    /** Index of the selected profile, derived from selected_link. */
    public static int selected(Context ctx) {
        String link = selectedLink(ctx);
        if (!link.isEmpty()) {
            int idx = indexOfLink(load(ctx), link);
            if (idx >= 0) return idx;
        }
        return prefs(ctx).getInt(KEY_SELECTED, 0);
    }

    public static void setSelected(Context ctx, int idx) {
        List<Profile> profiles = load(ctx);
        if (idx >= 0 && idx < profiles.size()) {
            setSelectedLink(ctx, profiles.get(idx).link);
        } else {
            prefs(ctx).edit().putInt(KEY_SELECTED, idx).apply();
        }
    }

    private static int indexOfLink(List<Profile> profiles, String link) {
        if (link == null || link.isEmpty()) return -1;
        for (int i = 0; i < profiles.size(); i++) {
            if (link.equals(profiles.get(i).link)) return i;
        }
        return -1;
    }

    // ---- Xray subscriptions (v5.0) ----
    // Seeded once with the owner's default links; after that the
    // stored list is the user's (add/edit/remove in Profiles tab,
    // including removing every default). subs_seeded distinguishes
    // "never seeded" from "user removed them all".

    public static java.util.List<String> subscriptions(Context ctx) {
        SharedPreferences p = prefs(ctx);
        if (!p.getBoolean("subs_seeded", false)) {
            java.util.List<String> defaults = Subscriptions.defaults();
            // v5.2 commit(), not apply(): subscription links must
            // survive an immediate process kill (claim: "not
            // saved"). Migration flag set at seed time too.
            p.edit().putBoolean("subs_seeded", true)
                    .putBoolean("subs_migrated_v51", true)
                    .putString("subs", joinLines(defaults)).commit();
            return defaults;
        }
        String raw = p.getString("subs", "");
        java.util.List<String> out = new ArrayList<>();
        if (raw != null) {
            for (String line : raw.split("\n")) {
                if (!line.trim().isEmpty()) out.add(line.trim());
            }
        }
        java.util.List<String> cleaned = Subscriptions.clean(out);
        // v5.1 one-time migration: untouched ShatakVPN default is
        // replaced by the two new Zeus defaults.
        if (!p.getBoolean("subs_migrated_v51", false)) {
            java.util.List<String> migrated =
                    Subscriptions.migrateV51(cleaned);
            p.edit().putBoolean("subs_migrated_v51", true)
                    .putString("subs", joinLines(migrated)).commit();
            return migrated;
        }
        return cleaned;
    }

    public static void setSubscriptions(Context ctx,
                                        java.util.List<String> urls) {
        // v5.2 commit(): a just-added/edited subscription link is
        // durable before the UI reports it saved.
        prefs(ctx).edit().putBoolean("subs_seeded", true)
                .putBoolean("subs_migrated_v51", true)
                .putString("subs",
                        joinLines(Subscriptions.clean(urls))).commit();
    }

    /** save() + synchronous disk commit (subscription refresh). */
    public static void saveDurable(Context ctx,
                                   List<Profile> profiles) {
        save(ctx, profiles);
        // save() already queued an apply(); a commit of an empty
        // edit flushes pending applies to disk in order.
        prefs(ctx).edit().commit();
    }

    private static String joinLines(java.util.List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(l);
        }
        return sb.toString();
    }

    public static long subsUpdatedAt(Context ctx) {
        return prefs(ctx).getLong("subs_updated_at", 0);
    }

    public static void setSubsUpdatedAt(Context ctx, long at) {
        prefs(ctx).edit().putLong("subs_updated_at", at).commit();
    }

    // ---- Firefox Guardian enrollment state (v5.0) ----
    // Set when enrollment succeeds in FirefoxLoginActivity; the
    // token-paste path and sign-in both auto-enroll until this is
    // true. Cleared on sign-out / new token.

    public static boolean firefoxEnrolled(Context ctx) {
        return prefs(ctx).getBoolean("firefox_enrolled", false);
    }

    public static void setFirefoxEnrolled(Context ctx, boolean v) {
        prefs(ctx).edit().putBoolean("firefox_enrolled", v).apply();
    }

    // ---- language (canonical; was hamid_vpn_pro "lang") ----

    /** "fa" (default) or "en". */
    public static String language(Context ctx) {
        migrateLegacyPrefs(ctx);
        String v = prefs(ctx).getString("lang", "fa");
        return "en".equals(v) ? "en" : "fa";
    }

    public static void setLanguage(Context ctx, String lang) {
        prefs(ctx).edit()
                .putString("lang", "en".equals(lang) ? "en" : "fa")
                .apply();
        removeLegacy(ctx, "lang");
    }

    // ---- theme (v4.6): dark default, light optional ----

    /** True when the user picked the light theme. Default dark. */
    public static boolean lightTheme(Context ctx) {
        return prefs(ctx).getBoolean("light_theme", false);
    }

    public static void setLightTheme(Context ctx, boolean light) {
        prefs(ctx).edit().putBoolean("light_theme", light).apply();
    }

    // ---- Firefox country / last error (canonical hamid_xray) ----

    public static String firefoxCountry(Context ctx) {
        migrateLegacyPrefs(ctx);
        String v = prefs(ctx).getString("firefox_country", "");
        return v == null ? "" : v;
    }

    public static void setFirefoxCountry(Context ctx, String country) {
        prefs(ctx).edit().putString("firefox_country",
                country == null ? "" : country).apply();
        removeLegacy(ctx, "firefox_country");
    }

    public static String firefoxLastError(Context ctx) {
        migrateLegacyPrefs(ctx);
        String v = prefs(ctx).getString("firefox_last_error", "");
        return v == null ? "" : v;
    }

    public static void setFirefoxLastError(Context ctx, String error) {
        if (error == null || error.isEmpty()) {
            prefs(ctx).edit().remove("firefox_last_error").apply();
        } else {
            prefs(ctx).edit().putString("firefox_last_error", error).apply();
        }
        removeLegacy(ctx, "firefox_last_error");
    }

    public static void clearFirefoxLastError(Context ctx) {
        setFirefoxLastError(ctx, "");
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
        } catch (Exception e) {
            recordError("networkKey", e);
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

    /**
     * Returns true only if the session was stored and reads back
     * (issue 7). A null/empty token is rejected WITHOUT touching any
     * existing stored session (v4.5: it used to NPE on token.getBytes
     * inside the try, or worse, overwrite a good session).
     */
    public static boolean saveFirefoxSession(Context ctx, String token, String email) {
        if (token == null || token.trim().isEmpty()) {
            Log.e(TAG, "Store.saveFirefoxSession: empty token rejected");
            lastError = "saveFirefoxSession: empty token";
            return false;
        }
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, firefoxKey());
            byte[] enc = c.doFinal(token.getBytes("UTF-8"));
            boolean committed = prefs(ctx).edit()
                    .putString("firefox_session_enc",
                            Base64.encodeToString(enc, Base64.NO_WRAP))
                    .putString("firefox_session_iv",
                            Base64.encodeToString(c.getIV(), Base64.NO_WRAP))
                    .putString("firefox_email", email == null ? "" : email)
                    .commit();
            if (!committed) {
                lastError = "saveFirefoxSession: commit failed";
                Log.e(TAG, "Store.saveFirefoxSession: commit failed");
                return false;
            }
            removeLegacy(ctx, "firefox_session_enc");
            removeLegacy(ctx, "firefox_session_iv");
            removeLegacy(ctx, "firefox_email");
            return token.equals(firefoxSession(ctx));
        } catch (Exception e) {
            recordError("saveFirefoxSession", e);
            return false;
        }
    }

    public static String firefoxSession(Context ctx) {
        try {
            migrateLegacyPrefs(ctx);
            String enc = prefs(ctx).getString("firefox_session_enc", "");
            String iv = prefs(ctx).getString("firefox_session_iv", "");
            if (enc == null || iv == null || enc.isEmpty() || iv.isEmpty()) {
                return "";
            }
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, firefoxKey(),
                    new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
            return new String(c.doFinal(Base64.decode(enc, Base64.NO_WRAP)), "UTF-8");
        } catch (Exception e) {
            recordError("firefoxSession", e);
            return "";
        }
    }

    public static String firefoxEmail(Context ctx) {
        migrateLegacyPrefs(ctx);
        String v = prefs(ctx).getString("firefox_email", "");
        return v == null ? "" : v;
    }

    public static void clearFirefoxSession(Context ctx) {
        prefs(ctx).edit().remove("firefox_session_enc")
                .remove("firefox_session_iv").remove("firefox_email")
                .putBoolean("firefox_enrolled", false).apply();
        removeLegacy(ctx, "firefox_session_enc");
        removeLegacy(ctx, "firefox_session_iv");
        removeLegacy(ctx, "firefox_email");
    }
}
