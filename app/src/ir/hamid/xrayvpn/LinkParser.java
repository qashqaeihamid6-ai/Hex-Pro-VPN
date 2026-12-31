package ir.hamid.xrayvpn;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Parses share links (vless / vmess / trojan / ss / socks) into an Xray
 * outbound JSON object. No server is bundled with the app; every outbound
 * comes from a link the user pastes or a subscription the user adds.
 */
public class LinkParser {

    /**
     * Hard cap for ONE share link (v4.5). Real links are well under
     * a few KB; 64 KiB leaves generous room for long Reality/xhttp
     * parameters while stopping a pasted multi-MB blob (or a whole
     * subscription body mistaken for one link) from reaching the
     * Base64/JSON parsers. Subscriptions are fetched and split into
     * individual links elsewhere, then each link is capped here.
     */
    public static final int MAX_LINK_LEN = 64 * 1024;

    public static class Parsed {
        public String name;
        public String protocol;
        public String address;
        public int port;
        public JSONObject outbound;
    }

    public static boolean isShareLink(String s) {
        if (s == null) return false;
        String t = s.trim().toLowerCase();
        if (t.length() > MAX_LINK_LEN) return false;
        return t.startsWith("vless://") || t.startsWith("vmess://") || t.startsWith("trojan://")
                || t.startsWith("ss://") || t.startsWith("socks://");
    }

    /**
     * Parse one share link. Every failure is a displayable Exception
     * with a Persian message (v4.5): raw NumberFormat/Base64/JSON
     * errors never reach the UI, and messages never echo the link
     * (it carries credentials).
     */
    public static Parsed parse(String link) throws Exception {
        if (link == null || link.trim().isEmpty()) {
            throw new Exception(I18n.t("لینک شناخته نشد"));
        }
        String t = link.trim();
        if (t.length() > MAX_LINK_LEN) {
            throw new Exception(I18n.t("لینک خیلی طولانی است"));
        }
        String lower = t.toLowerCase();
        try {
            if (lower.startsWith("vless://")) return parseVlessTrojan(t, false);
            if (lower.startsWith("trojan://")) return parseVlessTrojan(t, true);
            if (lower.startsWith("vmess://")) return parseVmess(t);
            if (lower.startsWith("ss://")) return parseShadowsocks(t);
            if (lower.startsWith("socks://")) return parseSocks(t);
        } catch (LinkException e) {
            throw e;
        } catch (Exception e) {
            // NumberFormatException, Base64 IllegalArgumentException,
            // JSONException, index errors on truncated links, …
            throw new Exception(I18n.t("لینک معتبر نیست"));
        }
        throw new Exception(I18n.t("لینک شناخته نشد"));
    }

    /** Already-displayable parse failure; parse() rethrows as-is. */
    static class LinkException extends Exception {
        LinkException(String message) { super(message); }
    }

    static int parsePort(String portStr) throws Exception {
        int port;
        try {
            port = Integer.parseInt(portStr == null ? "" : portStr.trim());
        } catch (NumberFormatException e) {
            throw new LinkException(I18n.t("پورت لینک معتبر نیست"));
        }
        return validatePort(port);
    }

    static int validatePort(int port) throws Exception {
        if (port < 1 || port > 65535) {
            throw new LinkException(I18n.t("پورت لینک معتبر نیست"));
        }
        return port;
    }

    /**
     * Host must be a hostname, IPv4 or IPv6 literal: non-empty, no
     * whitespace/control/URI delimiters (a %20 in the link decodes
     * to a space and must be rejected, not dialled), sane length.
     */
    static String validateHost(String host) throws Exception {
        if (host == null) {
            throw new LinkException(I18n.t("آدرس سرور در لینک معتبر نیست"));
        }
        String h = host.trim();
        boolean bad = h.isEmpty() || h.length() > 253
                || h.startsWith(".") || h.contains("..");
        if (!bad) {
            for (int i = 0; i < h.length(); i++) {
                char c = h.charAt(i);
                if (c <= ' ' || c == 0x7F || "/?#@[]\\<>{}|^`\"'".indexOf(c) >= 0) {
                    bad = true;
                    break;
                }
            }
        }
        if (bad) {
            throw new LinkException(I18n.t("آدرس سرور در لینک معتبر نیست"));
        }
        return h;
    }

    /** Credential/id: present, no whitespace/control, sane length. */
    static String validateId(String id) throws Exception {
        if (id == null || id.trim().isEmpty() || id.length() > 512) {
            throw new LinkException(I18n.t("شناسه در لینک نیست"));
        }
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (c <= ' ' || c == 0x7F) {
                throw new LinkException(I18n.t("شناسه در لینک نیست"));
            }
        }
        return id;
    }

    // ---------- helpers ----------

    static String decode(String s) {
        if (s == null) return "";
        try {
            // Share links are URIs, not form data: a literal '+' in a
            // password/uuid/name/query value is a plus, not a space.
            // URLDecoder implements form encoding and would turn it
            // into a space, corrupting credentials; protect it first.
            // Percent-escapes (%20 for space, %2B for plus) still work.
            return URLDecoder.decode(s.replace("+", "%2B"), "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    static Map<String, String> query(String q) {
        Map<String, String> m = new HashMap<>();
        if (q == null || q.isEmpty()) return m;
        for (String part : q.split("&")) {
            int i = part.indexOf('=');
            if (i > 0) m.put(decode(part.substring(0, i)).toLowerCase(), decode(part.substring(i + 1)));
            else if (!part.isEmpty()) m.put(decode(part).toLowerCase(), "");
        }
        return m;
    }

    static String b64decode(String s) throws Exception {
        if (s == null) throw new LinkException(I18n.t("لینک معتبر نیست"));
        String t = s.trim().replace('-', '+').replace('_', '/');
        // Reject non-Base64 garbage (e.g. vmess://@@@) ourselves:
        // Android's decoder throws, but some decoders silently skip
        // bad chars and would turn garbage into an empty payload.
        int pad = t.indexOf('=');
        String core = pad >= 0 ? t.substring(0, pad) : t;
        if (core.isEmpty()) throw new LinkException(I18n.t("لینک معتبر نیست"));
        for (int i = 0; i < core.length(); i++) {
            char c = core.charAt(i);
            boolean ok = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9') || c == '+' || c == '/';
            if (!ok) throw new LinkException(I18n.t("لینک معتبر نیست"));
        }
        if (pad >= 0) {
            for (int i = pad; i < t.length(); i++) {
                if (t.charAt(i) != '=') {
                    throw new LinkException(I18n.t("لینک معتبر نیست"));
                }
            }
        }
        while (t.length() % 4 != 0) t += "=";
        byte[] raw;
        try {
            raw = Base64.decode(t, Base64.DEFAULT);
        } catch (IllegalArgumentException e) {
            throw new LinkException(I18n.t("لینک معتبر نیست"));
        }
        return new String(raw, StandardCharsets.UTF_8);
    }

    /** Splits userinfo@host:port, handling [ipv6]:port. Returns {userinfo, host, port}. */
    static String[] splitAuthority(String authority) throws Exception {
        String userinfo = "";
        String hostPort = authority;
        int at = authority.lastIndexOf('@');
        if (at >= 0) {
            userinfo = authority.substring(0, at);
            hostPort = authority.substring(at + 1);
        }
        // Links like vless://id@host:443/?type=ws (or ...:443/#name)
        // leave a trailing '/' on the authority once the query and
        // fragment are stripped; without this the port parses as
        // "443/" and the whole link is rejected. Any path segment
        // after host:port is not part of the authority either.
        int slash = hostPort.indexOf('/');
        if (slash >= 0) hostPort = hostPort.substring(0, slash);
        String host;
        String portStr;
        if (hostPort.startsWith("[")) {
            int close = hostPort.indexOf(']');
            if (close < 0 || close + 1 >= hostPort.length()
                    || hostPort.charAt(close + 1) != ':') {
                throw new LinkException(I18n.t("پورت در لینک نیست"));
            }
            host = hostPort.substring(1, close);
            portStr = hostPort.substring(close + 2);
        } else {
            int colon = hostPort.lastIndexOf(':');
            if (colon < 0) throw new LinkException(I18n.t("پورت در لینک نیست"));
            host = hostPort.substring(0, colon);
            portStr = hostPort.substring(colon + 1);
        }
        return new String[]{userinfo, decode(host), portStr.trim()};
    }

    static JSONObject streamSettings(Map<String, String> p, String network, String security,
                                     String defaultSni) throws Exception {
        JSONObject stream = new JSONObject();
        String net = (network == null || network.isEmpty()) ? "tcp" : network.toLowerCase();
        if (net.equals("websocket")) net = "ws";
        // Current Xray core removed the HTTP (h2) transport; it migrated to
        // XHTTP stream-one H2/H3, so emit that instead of network=http.
        boolean wasHttp = net.equals("h2") || net.equals("http");
        if (wasHttp) net = "xhttp";
        stream.put("network", net);

        String sec = security == null ? "" : security.toLowerCase();
        if (sec.equals("tls") || sec.equals("reality")) {
            stream.put("security", sec);
            JSONObject tls = new JSONObject();
            String sni = firstNonEmpty(p.get("sni"), p.get("peer"), p.get("host"), defaultSni);
            if (sni != null && !sni.isEmpty()) tls.put("serverName", sni);
            String fp = p.get("fp");
            tls.put("fingerprint", (fp == null || fp.isEmpty()) ? "chrome" : fp);
            String alpn = p.get("alpn");
            if (alpn != null && !alpn.isEmpty()) {
                JSONArray arr = new JSONArray();
                for (String a : alpn.split(",")) arr.put(a.trim());
                tls.put("alpn", arr);
            }
            if (sec.equals("reality")) {
                tls.put("publicKey", str(p.get("pbk")));
                tls.put("shortId", str(p.get("sid")));
                String spx = p.get("spx");
                if (spx != null && !spx.isEmpty()) tls.put("spiderX", spx);
                stream.put("realitySettings", tls);
            } else {
                // Current Xray removed tlsSettings.allowInsecure (it
                // is rejected/ignored in favour of certificate
                // pinning via pinnedPeerCertSha256), so an
                // allowInsecure=1 link parameter is deliberately not
                // forwarded: the certificate is verified normally
                // instead of silently accepting any certificate.
                stream.put("tlsSettings", tls);
            }
        }

        String path = firstNonEmpty(p.get("path"), "/");
        String host = str(p.get("host"));
        if (net.equals("ws")) {
            JSONObject ws = new JSONObject();
            ws.put("path", path);
            if (!host.isEmpty()) {
                JSONObject headers = new JSONObject();
                headers.put("Host", host);
                ws.put("headers", headers);
            }
            stream.put("wsSettings", ws);
        } else if (net.equals("grpc")) {
            JSONObject grpc = new JSONObject();
            grpc.put("serviceName", str(p.get("servicename")));
            String mode = str(p.get("mode"));
            if (mode.equals("multi")) grpc.put("multiMode", true);
            String authority = str(p.get("authority"));
            if (!authority.isEmpty()) grpc.put("authority", authority);
            stream.put("grpcSettings", grpc);
        } else if (net.equals("xhttp") || net.equals("splithttp")) {
            JSONObject xh = new JSONObject();
            xh.put("path", path);
            if (!host.isEmpty()) xh.put("host", host);
            String mode = str(p.get("mode"));
            if (!mode.isEmpty()) xh.put("mode", mode);
            else if (wasHttp) xh.put("mode", "stream-one");
            stream.put("xhttpSettings", xh);
        } else if (net.equals("httpupgrade")) {
            JSONObject hu = new JSONObject();
            hu.put("path", path);
            if (!host.isEmpty()) hu.put("host", host);
            stream.put("httpupgradeSettings", hu);
        } else if (net.equals("kcp")) {
            JSONObject kcp = new JSONObject();
            JSONObject header = new JSONObject();
            header.put("type", firstNonEmpty(p.get("headertype"), "none"));
            kcp.put("header", header);
            String seed = str(p.get("seed"));
            if (!seed.isEmpty()) kcp.put("seed", seed);
            stream.put("kcpSettings", kcp);
        } else if (net.equals("tcp")) {
            String headerType = str(p.get("headertype"));
            if (headerType.equals("http")) {
                JSONObject tcp = new JSONObject();
                JSONObject header = new JSONObject();
                header.put("type", "http");
                JSONObject request = new JSONObject();
                request.put("version", "1.1");
                request.put("method", "GET");
                JSONArray paths = new JSONArray();
                paths.put(path);
                request.put("path", paths);
                JSONObject headers = new JSONObject();
                if (!host.isEmpty()) {
                    JSONArray hosts = new JSONArray();
                    hosts.put(host);
                    headers.put("Host", hosts);
                }
                request.put("headers", headers);
                header.put("request", request);
                tcp.put("header", header);
                stream.put("tcpSettings", tcp);
            }
        }
        return stream;
    }

    static String str(String s) {
        return s == null ? "" : s;
    }

    static String firstNonEmpty(String... vals) {
        for (String v : vals) if (v != null && !v.isEmpty()) return v;
        return "";
    }

    // ---------- protocols ----------

    private static Parsed parseVlessTrojan(String link, boolean trojan) throws Exception {
        String rest = link.substring(link.indexOf("://") + 3);
        String name = "";
        int hash = rest.indexOf('#');
        if (hash >= 0) {
            name = decode(rest.substring(hash + 1));
            rest = rest.substring(0, hash);
        }
        String queryStr = "";
        int q = rest.indexOf('?');
        if (q >= 0) {
            queryStr = rest.substring(q + 1);
            rest = rest.substring(0, q);
        }
        String[] parts = splitAuthority(rest);
        String credential = decode(parts[0]);
        if (trojan) {
            if (credential.isEmpty()) {
                throw new LinkException(I18n.t("شناسه در لینک نیست"));
            }
        } else {
            validateId(credential);
        }
        String host = validateHost(parts[1]);
        int port = parsePort(parts[2]);
        Map<String, String> p = query(queryStr);

        JSONObject outbound = new JSONObject();
        outbound.put("tag", "proxy");
        // Flat settings format required by current Xray core
        // (the old vnext/servers nesting was removed).
        JSONObject settings = new JSONObject();
        settings.put("address", host);
        settings.put("port", port);
        if (trojan) {
            outbound.put("protocol", "trojan");
            settings.put("password", credential);
        } else {
            outbound.put("protocol", "vless");
            settings.put("id", credential);
            settings.put("encryption", firstNonEmpty(p.get("encryption"), "none"));
            String flow = str(p.get("flow"));
            if (!flow.isEmpty()) settings.put("flow", flow);
        }
        outbound.put("settings", settings);
        String security = firstNonEmpty(p.get("security"), trojan ? "tls" : "none");
        outbound.put("streamSettings", streamSettings(p, p.get("type"), security, host));

        Parsed parsed = new Parsed();
        parsed.protocol = trojan ? "Trojan" : "VLESS";
        parsed.address = host;
        parsed.port = port;
        parsed.name = name.isEmpty() ? (parsed.protocol + " " + host + ":" + port) : name;
        parsed.outbound = outbound;
        return parsed;
    }

    private static Parsed parseVmess(String link) throws Exception {
        String body = link.substring("vmess://".length()).trim();
        int hash = body.indexOf('#');
        if (hash >= 0) body = body.substring(0, hash);
        JSONObject j = new JSONObject(b64decode(body));
        String host = validateHost(j.optString("add"));
        int port = j.optInt("port", 0);
        if (port == 0) port = parsePort(j.optString("port", ""));
        validatePort(port);
        String id = validateId(j.optString("id"));
        JSONObject settings = new JSONObject();
        settings.put("address", host);
        settings.put("port", port);
        settings.put("id", id);
        settings.put("security", firstNonEmpty(j.optString("scy"), "auto"));

        Map<String, String> p = new HashMap<>();
        p.put("path", j.optString("path"));
        p.put("host", j.optString("host"));
        p.put("sni", j.optString("sni"));
        p.put("alpn", j.optString("alpn"));
        p.put("fp", j.optString("fp"));
        p.put("headertype", j.optString("type"));
        p.put("servicename", j.optString("path"));
        String net = firstNonEmpty(j.optString("net"), "tcp");
        String security = j.optString("tls").equals("tls") ? "tls" : "none";

        JSONObject outbound = new JSONObject();
        outbound.put("tag", "proxy");
        outbound.put("protocol", "vmess");
        outbound.put("settings", settings);
        outbound.put("streamSettings", streamSettings(p, net, security, host));

        Parsed parsed = new Parsed();
        parsed.protocol = "VMess";
        parsed.address = host;
        parsed.port = port;
        String ps = j.optString("ps");
        parsed.name = ps.isEmpty() ? ("VMess " + host + ":" + port) : ps;
        parsed.outbound = outbound;
        return parsed;
    }

    private static Parsed parseShadowsocks(String link) throws Exception {
        String rest = link.substring("ss://".length());
        String name = "";
        int hash = rest.indexOf('#');
        if (hash >= 0) {
            name = decode(rest.substring(hash + 1));
            rest = rest.substring(0, hash);
        }
        int q = rest.indexOf('?');
        if (q >= 0) rest = rest.substring(0, q); // plugin params not supported

        String method;
        String password;
        String host;
        int port;
        if (rest.contains("@")) {
            String[] parts = splitAuthority(rest);
            String userinfo = parts[0];
            String decoded;
            if (userinfo.contains(":")) {
                decoded = decode(userinfo);
            } else {
                decoded = b64decode(userinfo);
            }
            int colon = decoded.indexOf(':');
            if (colon < 0) throw new LinkException(I18n.t("فرمت ss درست نیست"));
            method = decoded.substring(0, colon);
            password = decoded.substring(colon + 1);
            host = validateHost(parts[1]);
            port = parsePort(parts[2]);
        } else {
            String decoded = b64decode(rest);
            int at = decoded.lastIndexOf('@');
            if (at < 0) throw new LinkException(I18n.t("فرمت ss درست نیست"));
            String userinfo = decoded.substring(0, at);
            int colon = userinfo.indexOf(':');
            if (colon < 0) throw new LinkException(I18n.t("فرمت ss درست نیست"));
            method = userinfo.substring(0, colon);
            password = userinfo.substring(colon + 1);
            String[] parts = splitAuthority(decoded.substring(at + 1));
            host = validateHost(parts[1]);
            port = parsePort(parts[2]);
        }

        if (method == null || !method.matches("[A-Za-z0-9][A-Za-z0-9-]*")
                || password == null || password.isEmpty()) {
            throw new LinkException(I18n.t("فرمت ss درست نیست"));
        }
        JSONObject settings = new JSONObject();
        settings.put("address", host);
        settings.put("port", port);
        settings.put("method", method);
        settings.put("password", password);

        JSONObject outbound = new JSONObject();
        outbound.put("tag", "proxy");
        outbound.put("protocol", "shadowsocks");
        outbound.put("settings", settings);

        Parsed parsed = new Parsed();
        parsed.protocol = "Shadowsocks";
        parsed.address = host;
        parsed.port = port;
        parsed.name = name.isEmpty() ? ("SS " + host + ":" + port) : name;
        parsed.outbound = outbound;
        return parsed;
    }

    private static Parsed parseSocks(String link) throws Exception {
        String rest = link.substring("socks://".length());
        String name = "";
        int hash = rest.indexOf('#');
        if (hash >= 0) {
            name = decode(rest.substring(hash + 1));
            rest = rest.substring(0, hash);
        }
        int q = rest.indexOf('?');
        if (q >= 0) rest = rest.substring(0, q);
        String[] parts = splitAuthority(rest);
        String userinfo = decode(parts[0]);
        String host = validateHost(parts[1]);
        int port = parsePort(parts[2]);

        JSONObject settings = new JSONObject();
        settings.put("address", host);
        settings.put("port", port);
        if (userinfo.contains(":")) {
            String user = userinfo.substring(0, userinfo.indexOf(':'));
            if (user.isEmpty()) {
                throw new LinkException(I18n.t("شناسه در لینک نیست"));
            }
            settings.put("user", user);
            settings.put("pass", userinfo.substring(userinfo.indexOf(':') + 1));
        } else if (!userinfo.isEmpty()) {
            settings.put("user", userinfo);
        }

        JSONObject outbound = new JSONObject();
        outbound.put("tag", "proxy");
        outbound.put("protocol", "socks");
        outbound.put("settings", settings);

        Parsed parsed = new Parsed();
        parsed.protocol = "SOCKS";
        parsed.address = host;
        parsed.port = port;
        parsed.name = name.isEmpty() ? ("SOCKS " + host + ":" + port) : name;
        parsed.outbound = outbound;
        return parsed;
    }
}
