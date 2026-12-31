package ir.hamid.xrayvpn;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayOutputStream;
import java.net.Socket;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Real network measurements: exit trace, ping and speed. No fake numbers. */
public class NetUtil {

    public static class Trace {
        public String ip = "";
        public String loc = "";
        public String colo = "";
        public String warp = "";
        public long pingMs = -1;
        /** warp | https | core — how the exit was verified. */
        public String verification = "";
    }

    private static Proxy socksProxy(int port) {
        return new Proxy(Proxy.Type.SOCKS, new InetSocketAddress("127.0.0.1", port));
    }

    private static HttpURLConnection open(String url, int socksPort, int timeoutMs) throws Exception {
        URL u = new URL(url);
        HttpURLConnection c = socksPort > 0
                ? (HttpURLConnection) u.openConnection(socksProxy(socksPort))
                : (HttpURLConnection) u.openConnection();
        c.setConnectTimeout(timeoutMs);
        c.setReadTimeout(timeoutMs);
        c.setRequestProperty("User-Agent", "HamidVPN-Pro/2.0");
        // Identity encoding: speed/trace byte counts must be wire
        // bytes, not gzip-decoded bytes (v4.5).
        c.setRequestProperty("Accept-Encoding", "identity");
        c.setRequestProperty("Cache-Control", "no-cache");
        c.setUseCaches(false);
        return c;
    }

    /**
     * Cloudflare trace through the given local SOCKS port (0 = direct).
     * This is the periodic exit check's probe: if the trace hostname
     * itself is blocked/unreachable, retry once against the 1.1.1.1
     * literal (same trace payload, valid IP SAN, no local DNS needed)
     * before reporting failure — a blocked trace host must not mark a
     * healthy tunnel unverified. Semantics are unchanged: the result
     * still carries ip/warp, so warp=off leak detection still applies
     * (unlike a generate_204, which proves reachability only; see
     * exitReachable204).
     */
    /** Trace failure kinds (v4.5): why the exit check failed. */
    public static final String TRACE_SOCKS_FAILURE = "socks";
    public static final String TRACE_HOST_BLOCKED = "host";
    public static final String TRACE_TUNNEL_FAILURE = "tunnel";

    public static class TraceException extends Exception {
        public final String kind;
        TraceException(String kind, String message, Throwable cause) {
            super(message, cause);
            this.kind = kind;
        }
    }

    /**
     * Classify a trace failure (pure, unit-testable). A refused /
     * unauthenticated LOCAL SOCKS proxy means the tunnel core is
     * down: retrying the same dead proxy against another hostname
     * only wastes the timeout budget, so trace() does not retry.
     * DNS/SSL/HTTP failures point at the trace hostname itself
     * (blocked SNI, poisoned DNS, filtering page): the 1.1.1.1
     * literal retry is exactly the distinguishing test. Timeouts /
     * resets with a live SOCKS listener are ambiguous (DPI drop of
     * the hostname vs dead tunnel) and also get the short literal
     * retry, classified tunnel if that fails too.
     */
    public static String classifyTraceFailure(Throwable e, int socksPort) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            String msg = String.valueOf(t.getMessage()).toLowerCase(Locale.US);
            if (socksPort > 0 && (t instanceof java.net.ConnectException
                    || msg.contains("socks") || msg.contains("proxy")
                    || msg.contains("authentication failed"))) {
                return TRACE_SOCKS_FAILURE;
            }
            if (t instanceof java.net.UnknownHostException
                    || t instanceof javax.net.ssl.SSLException
                    || msg.startsWith("http ")) {
                return TRACE_HOST_BLOCKED;
            }
        }
        return TRACE_TUNNEL_FAILURE;
    }

    public static Trace trace(int socksPort, int timeoutMs) throws Exception {
        return trace(socksPort, timeoutMs, null, null);
    }

    /** trace with explicit SOCKS credentials (null = ChainAuth). */
    public static Trace trace(int socksPort, int timeoutMs,
                              String user, String pass) throws Exception {
        ChainAuth.installAuthenticator();
        ChainAuth.setThreadCredentials(user, pass);
        try {
            return traceInternal(socksPort, timeoutMs);
        } finally {
            ChainAuth.clearThreadCredentials();
        }
    }

    private static Trace traceInternal(int socksPort, int timeoutMs)
            throws Exception {
        try {
            return traceFrom("https://www.cloudflare.com/cdn-cgi/trace",
                    socksPort, timeoutMs);
        } catch (Exception primary) {
            String kind = classifyTraceFailure(primary, socksPort);
            if (TRACE_SOCKS_FAILURE.equals(kind)) {
                // Local SOCKS/core down: no wasteful retry through
                // the same dead proxy.
                throw new TraceException(kind,
                        "local SOCKS proxy unavailable: " + primary, primary);
            }
            try {
                return traceFrom("https://1.1.1.1/cdn-cgi/trace",
                        socksPort, Math.min(timeoutMs, 3000));
            } catch (Exception retry) {
                String retryKind = classifyTraceFailure(retry, socksPort);
                throw new TraceException(
                        TRACE_SOCKS_FAILURE.equals(retryKind)
                                ? retryKind : kind,
                        "trace failed (" + kind + "): " + retry, retry);
            }
        }
    }

    private static Trace traceFrom(String url, int socksPort, int timeoutMs)
            throws Exception {
        long t0 = System.nanoTime();
        HttpURLConnection c = open(url, socksPort, timeoutMs);
        int code = c.getResponseCode();
        if (code >= 400) {
            c.disconnect();
            throw new Exception("HTTP " + code + " from trace host");
        }
        Map<String, String> kv = new HashMap<>();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                int eq = line.indexOf('=');
                if (eq > 0) kv.put(line.substring(0, eq), line.substring(eq + 1));
            }
        } finally {
            c.disconnect();
        }
        Trace t = new Trace();
        t.ip = kv.containsKey("ip") ? kv.get("ip") : "";
        t.loc = kv.containsKey("loc") ? kv.get("loc") : "";
        t.colo = kv.containsKey("colo") ? kv.get("colo") : "";
        t.warp = kv.containsKey("warp") ? kv.get("warp") : "";
        t.pingMs = (System.nanoTime() - t0) / 1000000L;
        if (t.ip.isEmpty()) throw new Exception(I18n.t("trace بدون IP برگشت"));
        return t;
    }

    /**
     * Liveness-only fallback for the periodic exit check: HTTPS
     * generate_204 through the local SOCKS port (domain resolved
     * inside the tunnel). Returns ping ms, or -1 when no endpoint
     * answered. A 204 proves the tunnel carries HTTPS; it carries no
     * exit IP and no warp flag, so it must never by itself promote a
     * WARP mode to verified or clear a warp=off leak — use it only to
     * tell "trace host blocked, tunnel alive" from a real outage.
     */
    public static long exitReachable204(int socksPort, int timeoutMs) {
        String[][] hosts = {
                {"cp.cloudflare.com", "/generate_204"},
                {"connectivitycheck.gstatic.com", "/generate_204"},
                {"www.gstatic.com", "/generate_204"}};
        for (String[] f : hosts) {
            long t0 = System.nanoTime();
            String r = httpsGet(0, socksPort, f[0], f[1],
                    Math.min(timeoutMs, 6000));
            if (r != null && r.startsWith("HTTP/1.") && r.contains(" 204")) {
                return Math.max(1L, (System.nanoTime() - t0) / 1000000L);
            }
        }
        return -1;
    }


    /** Parse a Cloudflare trace body; null when it carries no IP. */
    public static Trace parseTrace(String body) {
        if (body == null) return null;
        Map<String, String> kv = new HashMap<>();
        for (String line : body.split("\\r?\\n")) {
            int eq = line.indexOf('=');
            if (eq > 0) kv.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
        }
        if (!kv.containsKey("ip") || kv.get("ip").isEmpty()) return null;
        Trace t = new Trace();
        t.ip = kv.get("ip");
        t.loc = kv.containsKey("loc") ? kv.get("loc") : "";
        t.colo = kv.containsKey("colo") ? kv.get("colo") : "";
        t.warp = kv.containsKey("warp") ? kv.get("warp") : "";
        return t;
    }

    /**
     * Is this trace a healthy exit for the mode? WARP modes must show
     * warp=on/plus (warp=off means traffic leaked direct and must be
     * rejected); Psiphon/Xray exits legitimately show warp=off and only
     * need a real IP. (v2.2 accepted any IP for every mode, and its
     * HttpURLConnection SOCKS probe resolved names locally, so a
     * poisoned/blocked local DNS could reject a healthy tunnel.)
     */
    public static boolean traceAccepted(String mode, Trace t) {
        if (t == null || t.ip == null || t.ip.isEmpty()) return false;
        if ("psiphon".equals(mode) || "psiphon-warp".equals(mode)
                || "xray".equals(mode) || "firefox".equals(mode)) return true;
        return "on".equals(t.warp) || "plus".equals(t.warp);
    }

    /**
     * Probe the tunnel the way LML-VPN does: raw HTTP CONNECT to the
     * core's HTTP proxy (or raw SOCKS5 with the domain name, so DNS is
     * resolved inside the tunnel, never locally), TLS with SNI, then
     * Cloudflare trace; generate_204 fallbacks prove real HTTPS when
     * the trace host itself is blocked. Returns null when nothing
     * answered; a warp=off trace for a WARP mode returns a Trace with
     * verification "warp-off" so the caller rejects it explicitly.
     */
    public static Trace probeTunnel(String mode, int httpPort, int socksPort,
                                    int timeoutMs) {
        return probeTunnel(mode, httpPort, socksPort, timeoutMs, true);
    }

    /** probeTunnel with optional generate_204 fallbacks (v2.8 fast
     *  path skips them once the core validated the tunnel itself). */
    public static Trace probeTunnel(String mode, int httpPort, int socksPort,
                                    int timeoutMs, boolean fallbacks) {
        return probeTunnel(mode, httpPort, socksPort, timeoutMs, fallbacks,
                null, null);
    }

    /** probeTunnel with explicit SOCKS credentials (null = ChainAuth). */
    public static Trace probeTunnel(String mode, int httpPort, int socksPort,
                                    int timeoutMs, boolean fallbacks,
                                    String user, String pass) {
        long t0 = System.nanoTime();
        String body = httpsGet(httpPort, socksPort, "www.cloudflare.com",
                "/cdn-cgi/trace", Math.min(timeoutMs, 6000), user, pass);
        Trace t = parseTrace(body);
        if (t != null) {
            t.pingMs = (System.nanoTime() - t0) / 1000000L;
            if (traceAccepted(mode, t)) {
                t.verification = ("on".equals(t.warp) || "plus".equals(t.warp))
                        ? "warp" : "https";
                return t;
            }
            t.verification = "warp-off";
            return t;
        }
        if (!fallbacks) return null;
        String[][] fallbackHosts = {
                {"cp.cloudflare.com", "/generate_204"},
                {"connectivitycheck.gstatic.com", "/generate_204"},
                {"www.gstatic.com", "/generate_204"}};
        for (String[] f : fallbackHosts) {
            String r = httpsGet(httpPort, socksPort, f[0], f[1],
                    Math.min(timeoutMs, 6000), user, pass);
            if (r != null && r.startsWith("HTTP/1.") && r.contains(" 204")) {
                Trace ok = new Trace();
                ok.verification = "https";
                ok.pingMs = (System.nanoTime() - t0) / 1000000L;
                return ok;
            }
        }
        return null;
    }

    /** HTTPS GET through the local HTTP-CONNECT or SOCKS5 proxy. */
    static String httpsGet(int httpPort, int socksPort, String host,
                           String path, int timeoutMs) {
        return httpsGet(httpPort, socksPort, host, path, timeoutMs, null, null);
    }

    static String httpsGet(int httpPort, int socksPort, String host,
                           String path, int timeoutMs,
                           String user, String pass) {
        Socket raw = null;
        try {
            raw = new Socket();
            raw.connect(new InetSocketAddress("127.0.0.1",
                    httpPort > 0 ? httpPort : socksPort), timeoutMs);
            raw.setSoTimeout(timeoutMs);
            OutputStream out = raw.getOutputStream();
            InputStream in = raw.getInputStream();
            if (httpPort > 0) {
                out.write(("CONNECT " + host + ":443 HTTP/1.1\r\nHost: "
                        + host + ":443\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                out.flush();
                String head = readHead(in);
                if (head == null || !head.contains(" 200")) return null;
            } else {
                // SOCKS5, domain-name address type: DNS inside the
                // tunnel. Offer noauth AND username/password (v4.5):
                // our own Xray SOCKS inbound now requires ChainAuth
                // credentials, while the Aether/Firefox chained
                // servers are noauth and simply pick method 0.
                out.write(new byte[]{5, 2, 0, 2});
                out.flush();
                byte[] hello = readN(in, 2);
                if (hello == null || hello[0] != 5) return null;
                if (hello[1] == 2) {
                    String credUser = (user != null && !user.isEmpty())
                            ? user : ChainAuth.user();
                    String credPass = (user != null && !user.isEmpty())
                            ? (pass == null ? "" : pass) : ChainAuth.pass();
                    byte[] u = credUser.getBytes(StandardCharsets.UTF_8);
                    byte[] pw = credPass.getBytes(StandardCharsets.UTF_8);
                    ByteArrayOutputStream auth = new ByteArrayOutputStream();
                    auth.write(1); // RFC 1929 sub-negotiation version
                    auth.write(u.length); auth.write(u);
                    auth.write(pw.length); auth.write(pw);
                    out.write(auth.toByteArray());
                    out.flush();
                    byte[] authRep = readN(in, 2);
                    if (authRep == null || authRep[0] != 1 || authRep[1] != 0) {
                        return null;
                    }
                } else if (hello[1] != 0) {
                    return null; // 0xFF: no acceptable method
                }
                byte[] hb = host.getBytes(StandardCharsets.UTF_8);
                ByteArrayOutputStream req = new ByteArrayOutputStream();
                req.write(new byte[]{5, 1, 0, 3, (byte) hb.length});
                req.write(hb);
                req.write(new byte[]{1, (byte) 0xBB}); // 443
                out.write(req.toByteArray());
                out.flush();
                byte[] rep = readN(in, 4);
                if (rep == null || rep[0] != 5 || rep[1] != 0) return null;
                int atyp = rep[3];
                if (atyp == 1) { if (readN(in, 6) == null) return null; }
                else if (atyp == 3) {
                    byte[] len = readN(in, 1);
                    if (len == null || readN(in, (len[0] & 0xFF) + 2) == null) return null;
                } else if (atyp == 4) { if (readN(in, 18) == null) return null; }
                else return null;
            }
            javax.net.ssl.SSLSocketFactory f =
                    (javax.net.ssl.SSLSocketFactory) javax.net.ssl.SSLSocketFactory.getDefault();
            javax.net.ssl.SSLSocket tls =
                    (javax.net.ssl.SSLSocket) f.createSocket(raw, host, 443, true);
            // Hostname verification is NOT automatic on a raw SSLSocket
            // (unlike HttpsURLConnection): without HTTPS endpoint
            // identification any CA-signed cert for any name would be
            // accepted for `host`. Same setup as FirefoxProxy.openTls.
            javax.net.ssl.SSLParameters params = tls.getSSLParameters();
            params.setEndpointIdentificationAlgorithm("HTTPS");
            if (!host.matches("[0-9.]+") && !host.contains(":")) {
                params.setServerNames(java.util.Collections.singletonList(
                        new javax.net.ssl.SNIHostName(host)));
            }
            tls.setSSLParameters(params);
            tls.setSoTimeout(timeoutMs);
            tls.startHandshake();
            OutputStream tout = tls.getOutputStream();
            tout.write(("GET " + path + " HTTP/1.1\r\nHost: " + host
                    + "\r\nConnection: close\r\nAccept-Encoding: identity\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8));
            tout.flush();
            InputStream tin = tls.getInputStream();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int n;
            while ((n = tin.read(chunk)) > 0) {
                buf.write(chunk, 0, n);
                if (buf.size() > 65536) break;
            }
            String resp = new String(buf.toByteArray(), StandardCharsets.UTF_8);
            int split = resp.indexOf("\r\n\r\n");
            if (split < 0) return null;
            String head = resp.substring(0, split);
            String respBody = resp.substring(split + 4);
            // generate_204 has no body; return the status line for it.
            return respBody.isEmpty() ? head : respBody;
        } catch (Exception e) {
            return null;
        } finally {
            if (raw != null) try { raw.close(); } catch (Exception ignored) {}
        }
    }

    private static String readHead(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int matched = 0;
        int b;
        while ((b = in.read()) >= 0) {
            buf.write(b);
            if (buf.size() > 16384) return null;
            if ((matched == 0 || matched == 2) && b == '\r') matched++;
            else if ((matched == 1 || matched == 3) && b == '\n') {
                matched++;
                if (matched == 4) break;
            } else matched = 0;
        }
        return buf.size() == 0 ? null
                : new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    private static byte[] readN(InputStream in, int n) throws Exception {
        byte[] buf = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(buf, off, n - off);
            if (r < 0) return null;
            off += r;
        }
        return buf;
    }

    /**
     * Median ping of n trace requests, -1 when none succeeds.
     * Failed traces (exception, or a negative pingMs — the
     * Trace default is -1) are ignored entirely: they must never
     * enter the sample set as 0/-1 and drag the median to a fake
     * "0 ms". A successful sub-millisecond trace is reported as
     * 1 ms, so 0 is never returned.
     */
    public static long pingMedian(int socksPort, int n) {
        if (n <= 0) return -1;
        long[] vals = new long[n];
        int ok = 0;
        for (int i = 0; i < n; i++) {
            try {
                long ping = trace(socksPort, 8000).pingMs;
                if (ping >= 0) vals[ok++] = Math.max(1L, ping);
            } catch (Exception ignored) {
            }
        }
        if (ok == 0) return -1;
        java.util.Arrays.sort(vals, 0, ok);
        return Math.max(1L, vals[ok / 2]);
    }

    public interface Progress {
        void onProgress(double mbps);
    }

    /**
     * Content-Length sanity for the speed download (pure): a
     * declared length far from what was requested means a filtering
     * page / error body / compressed stream, not a speed sample.
     * -1 (chunked, undeclared) is acceptable; the byte count read
     * is checked separately.
     */
    public static boolean downloadLengthSane(long contentLength, int requested) {
        if (contentLength < 0) return true;
        return contentLength >= 100000 && contentLength <= requested * 2L;
    }

    /** Download speed in Mbps from Cloudflare's speed endpoint. */
    public static double downloadMbps(int socksPort, Progress progress) throws Exception {
        int bytes = 10_000_000;
        HttpURLConnection c = open("https://speed.cloudflare.com/__down?bytes=" + bytes,
                socksPort, 15000);
        long total = 0;
        long t0 = System.nanoTime();
        byte[] buf = new byte[65536];
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new Exception(I18n.t("دانلود کامل نشد") + " HTTP " + code);
            long declared = c.getContentLengthLong();
            if (!downloadLengthSane(declared, bytes)) {
                throw new Exception(I18n.t("دانلود کامل نشد")
                        + " content-length=" + declared);
            }
            try (InputStream in = c.getInputStream()) {
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > bytes + 1024L * 1024L) break; // runaway body cap
                    if (progress != null && total % (1024 * 1024) < 65536) {
                        double sec = (System.nanoTime() - t0) / 1e9;
                        if (sec > 0.2) progress.onProgress(total * 8.0 / sec / 1e6);
                    }
                }
            }
            // Truncated stream: EOF well before the declared length
            // is a broken tunnel, not a (fake, inflated) speed.
            if (declared > 0 && total < declared * 9 / 10) {
                throw new Exception(I18n.t("دانلود کامل نشد")
                        + " " + total + "/" + declared);
            }
        } finally {
            c.disconnect();
        }
        double sec = (System.nanoTime() - t0) / 1e9;
        if (total < 100000 || sec <= 0) throw new Exception(I18n.t("دانلود کامل نشد"));
        return total * 8.0 / sec / 1e6;
    }

    /** Upload speed in Mbps to Cloudflare's speed endpoint. */
    public static double uploadMbps(int socksPort, Progress progress) throws Exception {
        int bytes = 4_000_000;
        HttpURLConnection c = open("https://speed.cloudflare.com/__up", socksPort, 15000);
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setFixedLengthStreamingMode(bytes);
        c.setRequestProperty("Content-Type", "application/octet-stream");
        byte[] chunk = new byte[65536];
        java.util.Arrays.fill(chunk, (byte) 7);
        long sent = 0;
        long t0 = System.nanoTime();
        try (OutputStream out = c.getOutputStream()) {
            while (sent < bytes) {
                int n = (int) Math.min(chunk.length, bytes - sent);
                out.write(chunk, 0, n);
                sent += n;
                if (progress != null && sent % (512 * 1024) < 65536) {
                    double sec = (System.nanoTime() - t0) / 1e9;
                    if (sec > 0.2) progress.onProgress(sent * 8.0 / sec / 1e6);
                }
            }
            out.flush();
        }
        int code = c.getResponseCode();
        c.disconnect();
        double sec = (System.nanoTime() - t0) / 1e9;
        if (code >= 400 || sec <= 0) throw new Exception(I18n.t("آپلود ناموفق: ") + code);
        return sent * 8.0 / sec / 1e6;
    }

    public static String flagEmoji(String loc) {
        if (loc == null || loc.length() != 2) return "🌐";
        String up = loc.toUpperCase(Locale.US);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 2; i++) {
            char ch = up.charAt(i);
            if (ch < 'A' || ch > 'Z') return "🌐";
            sb.appendCodePoint(0x1F1E6 + (ch - 'A'));
        }
        return sb.toString();
    }

    /**
     * v4.9 hide-IP eye: mask an exit IP for display (screenshots,
     * shoulder-surfing). IPv4 keeps its shape with every octet
     * hidden; IPv6 collapses to a fixed mask. Empty stays empty;
     * anything unrecognised is fully masked, never shown raw.
     */
    public static String maskIp(String ip) {
        if (ip == null || ip.trim().isEmpty()) return "";
        String v = ip.trim();
        if (v.contains(":")) return "\u2022\u2022\u2022:\u2022\u2022\u2022:\u2022\u2022\u2022";
        String[] parts = v.split("\\.");
        if (parts.length == 4) {
            for (String part : parts) {
                if (part.isEmpty() || part.length() > 3) {
                    return "\u2022\u2022\u2022.\u2022\u2022\u2022.\u2022\u2022\u2022.\u2022\u2022\u2022";
                }
                for (int i = 0; i < part.length(); i++) {
                    if (!Character.isDigit(part.charAt(i))) {
                        return "\u2022\u2022\u2022.\u2022\u2022\u2022.\u2022\u2022\u2022.\u2022\u2022\u2022";
                    }
                }
            }
            return "\u2022\u2022\u2022.\u2022\u2022\u2022.\u2022\u2022\u2022.\u2022\u2022\u2022";
        }
        return "\u2022\u2022\u2022";
    }

    /** Display form of an exit IP honouring the hide-IP toggle. */
    public static String displayIp(String ip, boolean hidden) {
        if (ip == null || ip.isEmpty()) return "";
        return hidden ? maskIp(ip) : ip;
    }

    public static String countryFa(String loc) {
        if (loc == null || loc.length() != 2) return I18n.t("نامشخص");
        try {
            String lang = I18n.EN ? "en" : "fa";
            String name = new Locale(lang, loc.toUpperCase(Locale.US))
                    .getDisplayCountry(new Locale(lang));
            return name == null || name.isEmpty() ? loc : name;
        } catch (Exception e) {
            return loc;
        }
    }
}
