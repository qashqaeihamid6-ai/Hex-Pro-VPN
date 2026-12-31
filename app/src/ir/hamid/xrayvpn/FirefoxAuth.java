package ir.hamid.xrayvpn;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Firefox IP Protection auth (v3.1), native Java reimplementation.
 * Protocol documented by foxhole-vpn (MIT, Dier Cohen) AUTH.md and
 * Mozilla's own clients: session token -> HKDF/Hawk-signed FxA OAuth
 * token (VPN scope) -> Guardian ProxyPass + quota headers.
 * User's own Mozilla account only; no multi-account rotation.
 * Unofficial: not affiliated with Mozilla; 50 GB/month free tier.
 */
public final class FirefoxAuth {

    public static final String CLIENT_ID = "5882386c6d801776";
    public static final String FXA_API = "https://api.accounts.firefox.com/v1";
    public static final String GUARDIAN = "https://vpn.mozilla.org";
    public static final String SCOPES = "profile https://identity.mozilla.com/apps/vpn";

    public static final class Pass {
        public String token = "";
        public long expiresAtSec = 0;
        public long quotaLimit = -1;
        public long quotaRemaining = -1;
        public boolean unlimited = false;
        public String quotaReset = "";
    }

    private FirefoxAuth() {}

    /** v3.2: stage-tagged failure so UI/diag pinpoint where Firefox died:
     *  login|token|guardian|servers|probe|connect|exit. */
    public static final class StageException extends Exception {
        public final String stage; public final int code;
        public StageException(String stage, int code, String detail) {
            super(describe(stage, code, detail)); this.stage = stage; this.code = code;
        }
    }
    public static String stageLabelFa(String stage) {
        switch (stage == null ? "" : stage) {
            case "login": return "ورود موزیلا";
            case "token": return "گرفتن توکن موزیلا";
            case "guardian": return "مجوز فایرفاکس (Guardian)";
            case "servers": return "لیست سرورهای فایرفاکس";
            case "probe": return "بررسی سرورهای فایرفاکس";
            case "connect": return "اتصال به سرور فایرفاکس";
            case "exit": return "بررسی خروجی فایرفاکس";
            default: return "فایرفاکس";
        }
    }
    public static String describe(String stage, int code, String detail) {
        return "[firefox:" + stage + "] " + I18n.t(stageLabelFa(stage))
                + (code > 0 ? " (HTTP " + code + ")" : "")
                + (detail == null || detail.isEmpty() ? "" : ": " + detail);
    }
    public static boolean shouldRetry(int code) {
        return code == 408 || code == 502 || code == 503 || code == 504;
    }
    /** Local SOCKS of a running engine (control-plane route); 0 = none.
     *  Set by VpnEngineService: the previous engine's SOCKS while
     *  switching to Firefox, and the Firefox chain's own SOCKS once
     *  connected (pass refresh then rides the tunnel; the provider
     *  in VpnEngineService hands the in-flight refresh the current
     *  pass instead of deadlocking on the refresh lock). */
    public static volatile int controlSocksPort = 0;

    // v5.2 strict control-plane timeouts. Before: direct first,
    // 3 attempts x (15s connect + 20s read) + sleeps, SOCKS only
    // after all that -- with Mozilla direct blocked (filtered
    // network) a ProxyPass refresh hung for minutes, and the
    // eventual SOCKS attempt deadlocked against the pass lock.
    public static final int DIRECT_CONNECT_MS = 6000;
    public static final int DIRECT_READ_MS = 8000;
    public static final int SOCKS_CONNECT_MS = 6000;
    public static final int SOCKS_READ_MS = 10000;
    /** Hard cap on attempts per control-plane request. */
    public static final int MAX_CONTROL_ATTEMPTS = 3;

    /** Route order for one control-plane request: the running
     *  engine's SOCKS first when available (direct Mozilla is
     *  exactly what filtered networks block), direct as the
     *  fallback; direct only when no engine SOCKS is up.
     *  Entries are SOCKS ports, 0 = direct. */
    public static int[] routeOrder(int socksPort) {
        return socksPort > 0 ? new int[]{socksPort, 0} : new int[]{0};
    }
    public static int connectTimeoutMs(int route) {
        return route > 0 ? SOCKS_CONNECT_MS : DIRECT_CONNECT_MS;
    }
    public static int readTimeoutMs(int route) {
        return route > 0 ? SOCKS_READ_MS : DIRECT_READ_MS;
    }
    /** Worst-case wall time of one httpRetry call, for tests/docs. */
    public static long worstCaseControlMs(int socksPort) {
        long total = 0;
        for (int route : routeOrder(socksPort)) {
            total += connectTimeoutMs(route) + readTimeoutMs(route);
        }
        // One transient retry of the cheapest route + sleeps.
        return total + DIRECT_CONNECT_MS + DIRECT_READ_MS + 1000;
    }

    // Pass-refresh decisions (v5.2 anti-deadlock). While a refresh
    // is in flight on another thread -- e.g. the refresh itself
    // is riding the Firefox tunnel and the proxy worker asks for
    // a pass to dial Guardian -- the caller must NEVER block on
    // the refresh lock: that is a circular wait (refresh waits
    // for the HTTP response, the worker waits for the lock).
    public static final int PASS_USE_CURRENT = 0;
    public static final int PASS_REFRESH = 1;
    public static final int PASS_FAIL_FAST = 2;
    public static int passDecision(boolean refreshing,
                                   boolean sameThread,
                                   boolean hasToken,
                                   boolean expiredOrNear) {
        if (refreshing && !sameThread) {
            return hasToken ? PASS_USE_CURRENT : PASS_FAIL_FAST;
        }
        return expiredOrNear ? PASS_REFRESH : PASS_USE_CURRENT;
    }

    public static boolean isSessionToken(String s) {
        return s != null && s.trim().matches("[0-9a-fA-F]{64}");
    }

    public static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    public static String hexOf(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    /** HKDF-SHA256 (RFC 5869), empty salt allowed. */
    public static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info, int len)
            throws Exception {
        if (salt == null || salt.length == 0) salt = new byte[32];
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(salt, "HmacSHA256"));
        byte[] prk = mac.doFinal(ikm);
        byte[] out = new byte[len];
        byte[] t = new byte[0];
        int done = 0;
        for (int i = 1; done < len; i++) {
            mac.init(new SecretKeySpec(prk, "HmacSHA256"));
            mac.update(t);
            mac.update(info);
            mac.update((byte) i);
            t = mac.doFinal();
            int n = Math.min(t.length, len - done);
            System.arraycopy(t, 0, out, done, n);
            done += n;
        }
        return out;
    }

    /** onepw session credentials: {hawkIdHex, hmacKey}. */
    public static byte[][] sessionCredentials(String sessionToken) throws Exception {
        byte[] out = hkdf(hex(sessionToken.trim()), new byte[0],
                "identity.mozilla.com/picl/v1/sessionToken"
                        .getBytes(StandardCharsets.UTF_8), 64);
        byte[] id = new byte[32], key = new byte[32];
        System.arraycopy(out, 0, id, 0, 32);
        System.arraycopy(out, 32, key, 0, 32);
        return new byte[][]{id, key};
    }

    public static String hawkHeader(String method, String url, String body,
                                    byte[] id, byte[] key, long ts, String nonce)
            throws Exception {
        URL u = new URL(url);
        String hash = "";
        if (body != null) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            hash = Compat.b64(md.digest(
                    ("hawk.1.payload\napplication/json\n" + body + "\n")
                            .getBytes(StandardCharsets.UTF_8)));
        }
        String path = u.getPath() + (u.getQuery() == null ? "" : "?" + u.getQuery());
        int port = u.getPort() > 0 ? u.getPort() : 443;
        String normalized = "hawk.1.header\n" + ts + "\n" + nonce + "\n" + method
                + "\n" + path + "\n" + u.getHost() + "\n" + port + "\n" + hash + "\n\n";
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        String macB64 = Compat.b64(
                mac.doFinal(normalized.getBytes(StandardCharsets.UTF_8)));
        return "Hawk id=\"" + hexOf(id) + "\", ts=\"" + ts + "\", nonce=\"" + nonce
                + "\", " + (hash.isEmpty() ? "" : "hash=\"" + hash + "\", ")
                + "mac=\"" + macB64 + "\"";
    }

    private static String nonce() {
        byte[] b = new byte[6];
        new SecureRandom().nextBytes(b);
        return Compat.b64(b);
    }

    static final class Resp {
        int code; String body = ""; Map<String, String> headers = new HashMap<>();
    }

    /**
     * Detail for a response whose body is not usable JSON: stage and
     * HTTP code are preserved by StageException; the raw body (often an
     * HTML error page) is never shown to the user, only its type.
     */
    public static String nonJsonDetail(Resp r) {
        String ct = r == null ? null : r.headers.get("content-type");
        return I18n.t("پاسخ غیر JSON از موزیلا")
                + (ct == null || ct.isEmpty() ? "" : " (" + ct + ")");
    }

    /** Parse JSON body, or null when empty/non-JSON (never throws). */
    static JSONObject jsonOrNull(String body) {
        if (body == null) return null;
        String t = body.trim();
        if (!t.startsWith("{")) return null;
        try { return new JSONObject(t); } catch (Exception e) { return null; }
    }

    static Resp http(String method, String url, String body,
                     Map<String, String> headers) throws Exception {
        return http(method, url, body, headers, 0);
    }

    static Resp http(String method, String url, String body,
                     Map<String, String> headers, int socksPort) throws Exception {
        HttpURLConnection c = socksPort > 0
                ? (HttpURLConnection) new URL(url).openConnection(new Proxy(
                        Proxy.Type.SOCKS, new InetSocketAddress("127.0.0.1", socksPort)))
                : (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(connectTimeoutMs(socksPort));
        c.setReadTimeout(readTimeoutMs(socksPort));
        c.setRequestMethod(method);
        c.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Android 14; Mobile; rv:140.0) Gecko/140.0 Firefox/140.0");
        if (headers != null) for (Map.Entry<String, String> e : headers.entrySet()) {
            c.setRequestProperty(e.getKey(), e.getValue());
        }
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = c.getOutputStream()) {
                o.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        Resp r = new Resp();
        try {
        r.code = c.getResponseCode();
        for (Map.Entry<String, java.util.List<String>> e : c.getHeaderFields().entrySet()) {
            if (e.getKey() != null && !e.getValue().isEmpty()) {
                r.headers.put(e.getKey().toLowerCase(), e.getValue().get(0));
            }
        }
        // Body is optional: status/headers already captured above, so a
        // missing or unreadable body must not lose the HTTP code.
        try {
            InputStream in = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
            StringBuilder sb = new StringBuilder();
            if (in != null) {
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
            }
            r.body = sb.toString();
        } catch (Exception bodyError) {
            r.body = "";
        }
        return r;
        } finally {
            c.disconnect();
        }
    }

    /**
     * v5.2 control-plane routing: running-engine SOCKS first when
     * available, direct fallback; direct only otherwise. Strict
     * per-route timeouts (see constants) and at most
     * MAX_CONTROL_ATTEMPTS attempts total, so a blocked direct
     * path can no longer hang a ProxyPass refresh: worst case is
     * worstCaseControlMs(controlSocksPort), not minutes.
     * A route that answers 406/451 (region/method refusal, the
     * filtered-network signature) falls through to the next
     * route; a transient 408/502/503/504 retries the same route
     * once within the attempt cap. Hawk headers are per-request
     * but a replay within seconds is what the old code did too.
     */
    static Resp httpRetry(String stage, String method, String url,
                          String body, Map<String, String> headers)
            throws Exception {
        int[] routes = routeOrder(controlSocksPort);
        Exception lastIo = null;
        Resp lastResp = null;
        int attempts = 0;
        for (int route : routes) {
            boolean retriedTransient = false;
            while (attempts < MAX_CONTROL_ATTEMPTS) {
                attempts++;
                try {
                    Resp r = http(method, url, body, headers, route);
                    lastResp = r;
                    if ((r.code == 406 || r.code == 451)
                            && route != routes[routes.length - 1]) {
                        break; // try the next route
                    }
                    if (shouldRetry(r.code) && !retriedTransient
                            && attempts < MAX_CONTROL_ATTEMPTS) {
                        retriedTransient = true;
                        try { Thread.sleep(500); }
                        catch (Exception ignored) {}
                        continue;
                    }
                    return r;
                } catch (java.io.IOException e) {
                    lastIo = e;
                    // IO failure: next route. Direct-only (no
                    // engine up) gets one same-route retry for a
                    // flaky network, still within the cap.
                    if (routes.length == 1 && attempts < 2) {
                        try { Thread.sleep(500); }
                        catch (Exception ignored) {}
                        continue;
                    }
                    break;
                }
            }
        }
        if (lastResp != null) return lastResp;
        String host = new URL(url).getHost();
        throw new StageException(stage, 0, host + " "
                + (lastIo == null ? "" : lastIo.getClass().getSimpleName()
                   + (lastIo.getMessage() == null ? ""
                      : " " + lastIo.getMessage())));
    }

    /** Mint FxA OAuth access token from session token. */
    public static String mintAccessToken(String sessionToken) throws Exception {
        if (!isSessionToken(sessionToken)) {
            throw new StageException("login", 0, I18n.t("اول با حساب موزیلا وارد شو"));
        }
        String body = "{\"client_id\":\"" + CLIENT_ID
                + "\",\"grant_type\":\"fxa-credentials\",\"scope\":\"" + SCOPES
                + "\",\"ttl\":86400}";
        byte[][] creds = sessionCredentials(sessionToken);
        long ts = System.currentTimeMillis() / 1000;
        for (int attempt = 0; attempt < 2; attempt++) {
            Map<String, String> h = new HashMap<>();
            h.put("Authorization", hawkHeader("POST", FXA_API + "/oauth/token",
                    body, creds[0], creds[1], ts, nonce()));
            Resp r = httpRetry("token", "POST", FXA_API + "/oauth/token", body, h);
            JSONObject o = jsonOrNull(r.body);
            if (r.code == 200 && o != null && o.has("access_token")) {
                return o.getString("access_token");
            }
            if (o == null) {
                // e.g. an HTML 406/451/502 page: keep stage + HTTP code,
                // never surface the raw body or a JSON parse error.
                if (r.code == 406) throw new StageException("token", 406,
                        I18n.t("موزیلا درخواست را رد کرد؛ شبکه را عوض کن یا دوباره تلاش کن"));
                throw new StageException("token", r.code, nonJsonDetail(r));
            }
            int errno = o.optInt("errno", 0);
            if (errno == 111 && attempt == 0 && o.has("serverTime")) {
                ts = o.getLong("serverTime");
                continue;
            }
            if (errno == 110) throw new StageException("login", r.code,
                    I18n.t("نشست موزیلا تمام شده؛ دوباره وارد شو"));
            if (r.code == 406) throw new StageException("token", 406,
                    I18n.t("موزیلا درخواست را رد کرد؛ شبکه را عوض کن یا دوباره تلاش کن"));
            throw new StageException("token", r.code, "errno=" + errno);
        }
        throw new StageException("token", 0, "");
    }

    /** Guardian ProxyPass + quota from X-Quota-* headers. */
    public static Pass fetchPass(String accessToken) throws Exception {
        Map<String, String> h = new HashMap<>();
        h.put("Authorization", "Bearer " + accessToken);
        Resp r = httpRetry("guardian", "GET", GUARDIAN + "/api/v1/fpn/token", null, h);
        if (r.code == 401) throw new StageException("guardian", 401, I18n.t("ورود موزیلا رد شد؛ دوباره وارد شو"));
        if (r.code == 403) throw new StageException("guardian", 403, I18n.t("حساب هنوز برای VPN فایرفاکس فعال نشده؛ از تب فایرفاکس فعال‌سازی را بزن"));
        if (r.code == 429) throw new StageException("guardian", 429, I18n.t("سهمیه‌ی ماهانه‌ی فایرفاکس (۵۰ گیگ) تمام شده"));
        if (r.code == 451) throw new StageException("guardian", 451, I18n.t("VPN فایرفاکس در این منطقه در دسترس نیست"));
        if (r.code != 200) throw new StageException("guardian", r.code, nonJsonDetail(r));
        JSONObject o = jsonOrNull(r.body);
        if (o == null) throw new StageException("guardian", r.code, nonJsonDetail(r));
        Pass p = new Pass();
        p.token = o.optString("token", "");
        if (p.token.isEmpty()) throw new StageException("guardian", r.code, I18n.t("مجوز خالی برگشت"));
        p.expiresAtSec = jwtExp(p.token);
        parseQuota(p, r.headers);
        return p;
    }

    public static void parseQuota(Pass p, Map<String, String> headers) {
        p.unlimited = "true".equalsIgnoreCase(headers.get("x-quota-unlimited"));
        try {
            if (headers.containsKey("x-quota-limit")) {
                p.quotaLimit = Long.parseLong(headers.get("x-quota-limit"));
            }
            if (headers.containsKey("x-quota-remaining")) {
                p.quotaRemaining = Long.parseLong(headers.get("x-quota-remaining"));
            }
        } catch (Exception ignored) {}
        p.quotaReset = headers.getOrDefault("x-quota-reset", "");
    }

    public static long jwtExp(String jwt) {
        try {
            String[] parts = jwt.split("\\.");
            if (parts.length != 3) return 0;
            String b64 = parts[1];
            while (b64.length() % 4 != 0) b64 += "="; // JWT omits padding
            String payload = new String(Compat.b64UrlDecode(b64),
                    StandardCharsets.UTF_8);
            return new JSONObject(payload).optLong("exp", 0);
        } catch (Exception e) {
            return 0;
        }
    }

    public static String quotaText(Pass p) {
        if (p == null) return "";
        if (p.unlimited) return I18n.t("نامحدود");
        if (p.quotaRemaining < 0) return "";
        double gb = p.quotaRemaining / 1073741824.0;
        double max = p.quotaLimit > 0 ? p.quotaLimit / 1073741824.0 : 50;
        return String.format(java.util.Locale.US, "%.1f / %.0f GB", gb, max);
    }

    /** Mozilla sign-in page URL (oauth_webchannel_v1, as Firefox opens). */
    public static String signInUrl() {
        return "https://accounts.firefox.com/?context=oauth_webchannel_v1"
                + "&service=vpn&client_id=" + CLIENT_ID
                + "&state=" + random43() + "&code_challenge=" + random43()
                + "&code_challenge_method=S256&access_type=offline"
                + "&response_type=code&action=email&entrypoint=hexpro";
    }

    private static String random43() {
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 43; i++) sb.append(chars.charAt(r.nextInt(64)));
        return sb.toString();
    }

    /**
     * Guardian enrollment (v4.8). Root cause of the 403 «account
     * has no Firefox VPN access» on new accounts: signing in only
     * yields an FxA session; the account is not a Guardian proxy
     * user until it enrolls. Firefox enrolls by opening this URL
     * in a hidden browser carrying the FxA session cookies; it
     * redirects to /oauth/success?code=... on success or
     * /api/v1/fpn/error?error=... on failure. Only after that does
     * GET /api/v1/fpn/token (fetchPass) stop returning 403. Old
     * accounts enrolled elsewhere worked, which hid this. (Arman
     * activates the entitlement similarly — ideas only.)
     */
    public static String enrollUrl() {
        return GUARDIAN + "/api/v1/fpn/auth?experiment=alpha";
    }

    public static final int ENROLL_PENDING = 0;
    public static final int ENROLL_OK = 1;
    public static final int ENROLL_ERROR = 2;

    /** Parsed enrollment redirect. The success code value is
     *  deliberately never stored or returned (nothing logs it). */
    public static final class EnrollResult {
        public final int status;
        /** Sanitized error param for ENROLL_ERROR, else "". */
        public final String error;
        EnrollResult(int status, String error) {
            this.status = status; this.error = error;
        }
    }

    /** Pure parse of a main-frame URL during enrollment. Only the
     *  exact https://vpn.mozilla.org origin can settle it; every
     *  other URL (accounts leg, look-alikes, plain HTTP) is
     *  pending. */
    public static EnrollResult parseEnrollResult(String url) {
        EnrollResult pending = new EnrollResult(ENROLL_PENDING, "");
        if (url == null
                || !"https".equals(FirefoxLoginPolicy.schemeOf(url))
                || !"vpn.mozilla.org".equals(
                        FirefoxLoginPolicy.hostOf(url))) {
            return pending;
        }
        int schemeEnd = url.indexOf("://");
        int pathStart = url.indexOf('/', schemeEnd + 3);
        if (pathStart < 0) return pending;
        String rest = url.substring(pathStart);
        int hash = rest.indexOf('#');
        if (hash >= 0) rest = rest.substring(0, hash);
        String path = rest, query = "";
        int q = rest.indexOf('?');
        if (q >= 0) {
            path = rest.substring(0, q);
            query = rest.substring(q + 1);
        }
        java.util.Map<String, String> params = new HashMap<>();
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            try {
                params.put(java.net.URLDecoder.decode(
                                pair.substring(0, eq), "UTF-8"),
                        java.net.URLDecoder.decode(
                                pair.substring(eq + 1), "UTF-8"));
            } catch (Exception ignored) {}
        }
        if ("/api/v1/fpn/error".equals(path)) {
            return new EnrollResult(ENROLL_ERROR,
                    sanitizeEnrollError(params.get("error")));
        }
        if ("/oauth/success".equals(path)) {
            String code = params.get("code");
            if (code != null && !code.trim().isEmpty()) {
                return new EnrollResult(ENROLL_OK, "");
            }
        }
        return pending;
    }

    /** Error params are short machine tokens; anything else is
     *  reported as "unknown" so a crafted value cannot reach the
     *  log or a toast verbatim. */
    static String sanitizeEnrollError(String e) {
        if (e == null) return "unknown";
        String t = e.trim();
        return t.matches("[A-Za-z0-9_.\\-]{1,64}") ? t : "unknown";
    }

    /** WebChannel bridge JS injected into Mozilla's sign-in page. */
    public static final String CHANNEL_JS =
            "(()=>{if(location.hostname!=='accounts.firefox.com'||window.hexChannel)return;"
            + "window.hexChannel=true;"
            + "const post=m=>window.HexSignIn.postMessage(JSON.stringify(m));"
            + "const reply=(command,messageId,data)=>window.dispatchEvent(new CustomEvent("
            + "'WebChannelMessageToContent',{detail:{id:'account_updates',message:{command,messageId,data}}}));"
            + "window.addEventListener('WebChannelMessageToChrome',e=>{let d;"
            + "try{d=typeof e.detail==='string'?JSON.parse(e.detail):e.detail;}catch(_){return;}"
            + "if(!d||d.id!=='account_updates'||!d.message)return;"
            + "const{command,messageId,data}=d.message;"
            + "if(command==='fxaccounts:fxa_status')reply(command,messageId,{clientId:'" + CLIENT_ID
            + "',capabilities:{engines:[],multiService:true,pairing:false,"
            + "choose_what_to_sync:false,keys_optional:true,can_link_account_uid:true}});"
            + "else if(command==='fxaccounts:can_link_account')reply(command,messageId,{ok:true});"
            + "else if(command==='fxaccounts:oauth_flow_is_active')reply(command,messageId,{isActive:true});"
            + "else if(command==='fxaccounts:login'&&data&&data.sessionToken)"
            + "post({t:'login',email:data.email,sessionToken:data.sessionToken,uid:data.uid,verified:!!data.verified});"
            + "else if(command==='fxaccounts:oauth_login')post({t:'done'});});})();";
}
