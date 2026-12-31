package ir.hamid.xrayvpn;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Builds the full Xray JSON config around a user-supplied outbound.
 * No geoip/geosite rules are used, so the geo data files are not needed.
 */
public class ConfigBuilder {

    public static final int SOCKS_PORT = 10808;
    // Loopback HTTP inbound (v4.4): the Mozilla sign-in WebView is
    // pointed here so account creation rides the connected engine
    // (the app itself is excluded from the TUN, so without this
    // Mozilla saw the phone's real, region-blocked IP).
    public static final int HTTP_PORT = 10809;
    public static final int MTU = 1280; // v3.1 arman idea: IPv6 min, avoids frag on mobile

    /** Full config with TUN inbound, used when the VPN is on. */
    public static String buildVpnConfig(JSONObject proxyOutbound) throws Exception {
        return build(proxyOutbound, true).toString();
    }

    /**
     * TUN config whose proxy outbound is a local SOCKS5 server (the Aether
     * core). This is how WARP / MASQUE / gool traffic reaches the TUN.
     */
    public static String buildSocksChainConfig(int socksPort) throws Exception {
        return buildSocksChainConfig(socksPort, false);
    }

    /**
     * SOCKS-chain config; tcpDns forces Xray's built-in DNS onto TCP
     * (tcp://…) instead of UDP. Required for the Firefox engine: its
     * proxy rejects UDP, so plain UDP DNS servers would never answer
     * and every lookup through the TUN would time out.
     */
    public static String buildSocksChainConfig(int socksPort, boolean tcpDns)
            throws Exception {
        return buildSocksChainConfig(socksPort, tcpDns, null, null);
    }

    /**
     * SOCKS-chain config with upstream credentials (v4.5): when the
     * chained local SOCKS server itself requires username/password
     * auth, pass them here and they are emitted as the flat
     * settings.user/settings.pass the current core expects. Both
     * null/empty = noauth upstream (Aether/Firefox servers today).
     */
    public static String buildSocksChainConfig(int socksPort, boolean tcpDns,
                                               String user, String pass)
            throws Exception {
        if (socksPort < 1 || socksPort > 65535) {
            throw new Exception(I18n.t("پورت لینک معتبر نیست"));
        }
        JSONObject out = new JSONObject();
        out.put("tag", "proxy");
        out.put("protocol", "socks");
        JSONObject settings = new JSONObject();
        // Flat settings format required by current Xray core: the old
        // settings.servers[...] nesting was removed (core rejects it with
        // 'SOCKS outbound "settings.servers" has been removed...'), which
        // broke the whole TUN chain even when the tunnel itself validated.
        settings.put("address", "127.0.0.1");
        settings.put("port", socksPort);
        if (user != null && !user.isEmpty()
                && pass != null && !pass.isEmpty()) {
            settings.put("user", user);
            settings.put("pass", pass);
        }
        out.put("settings", settings);
        return build(out, true, tcpDns).toString();
    }

    /** Config without TUN, used only to measure the outbound delay. */
    public static String buildDelayConfig(JSONObject proxyOutbound) throws Exception {
        return build(proxyOutbound, false).toString();
    }

    private static JSONObject build(JSONObject proxyOutbound, boolean withTun)
            throws Exception {
        return build(proxyOutbound, withTun, false);
    }

    private static JSONObject build(JSONObject proxyOutbound, boolean withTun,
                                    boolean tcpDns) throws Exception {
        JSONObject root = new JSONObject();

        JSONObject log = new JSONObject();
        log.put("loglevel", "warning");
        root.put("log", log);

        JSONObject dns = new JSONObject();
        JSONArray dnsServers = new JSONArray();
        // tcp://… = DNS over TCP through the proxy outbound; needed
        // when the chained proxy (Firefox) rejects UDP outright.
        dnsServers.put(tcpDns ? "tcp://1.1.1.1" : "1.1.1.1");
        dnsServers.put(tcpDns ? "tcp://8.8.8.8" : "8.8.8.8");
        dns.put("servers", dnsServers);
        dns.put("queryStrategy", "UseIP");
        root.put("dns", dns);

        JSONArray inbounds = new JSONArray();
        if (withTun) {
            JSONObject tun = new JSONObject();
            tun.put("tag", "tun");
            tun.put("protocol", "tun");
            JSONObject tunSettings = new JSONObject();
            tunSettings.put("name", "hamid-tun");
            tunSettings.put("mtu", MTU);
            tun.put("settings", tunSettings);
            tun.put("sniffing", sniffing());
            inbounds.put(tun);
        }
        JSONObject socks = new JSONObject();
        socks.put("tag", "socks");
        // Loopback-only bind AND username/password auth (v4.5,
        // ChainAuth per-process credentials): never reachable from
        // the LAN, and other apps on the phone can no longer use
        // the tunnel through this port while the VPN runs. Our own
        // clients authenticate via NetUtil's RFC 1929 greeting or
        // ChainAuth's scoped Authenticator (HttpURLConnection).
        ChainAuth.installAuthenticator();
        socks.put("listen", "127.0.0.1");
        socks.put("port", SOCKS_PORT);
        socks.put("protocol", "socks");
        JSONObject socksSettings = new JSONObject();
        socksSettings.put("auth", "password");
        JSONArray accounts = new JSONArray();
        JSONObject account = new JSONObject();
        account.put("user", ChainAuth.user());
        account.put("pass", ChainAuth.pass());
        accounts.put(account);
        socksSettings.put("accounts", accounts);
        socksSettings.put("udp", true);
        socks.put("settings", socksSettings);
        socks.put("sniffing", sniffing());
        inbounds.put(socks);
        // HTTP inbound stays noauth ON PURPOSE (v4.5 decision):
        // its only client is the Mozilla sign-in WebView via
        // ProxyController, which cannot supply proxy credentials —
        // accounts here would 407 the sign-in. Loopback-only bind
        // is the mitigation; residual risk is other local apps
        // using 10809 while the VPN runs. Tightening further means
        // only opening this inbound during sign-in (service-side).
        JSONObject http = new JSONObject();
        http.put("tag", "http");
        http.put("listen", "127.0.0.1");
        http.put("port", HTTP_PORT);
        http.put("protocol", "http");
        http.put("sniffing", sniffing());
        inbounds.put(http);
        root.put("inbounds", inbounds);

        JSONArray outbounds = new JSONArray();
        outbounds.put(new JSONObject(proxyOutbound.toString()));
        outbounds.put(simpleOutbound("direct", "freedom"));
        outbounds.put(simpleOutbound("block", "blackhole"));
        JSONObject dnsOut = new JSONObject();
        dnsOut.put("tag", "dns-out");
        dnsOut.put("protocol", "dns");
        outbounds.put(dnsOut);
        root.put("outbounds", outbounds);

        JSONArray rules = new JSONArray();
        // DNS queries go to Xray's built-in DNS, which resolves through the proxy.
        JSONObject dnsRule = new JSONObject();
        dnsRule.put("type", "field");
        JSONArray dnsInbounds = new JSONArray();
        dnsInbounds.put("tun");
        dnsInbounds.put("socks");
        dnsInbounds.put("http");
        dnsRule.put("inboundTag", dnsInbounds);
        dnsRule.put("port", "53");
        dnsRule.put("outboundTag", "dns-out");
        rules.put(dnsRule);
        // Private / LAN addresses stay direct.
        JSONObject privateRule = new JSONObject();
        privateRule.put("type", "field");
        JSONArray privateIps = new JSONArray();
        String[] cidrs = {
                "0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8",
                "169.254.0.0/16", "172.16.0.0/12", "192.0.0.0/24", "192.0.2.0/24",
                "192.88.99.0/24", "192.168.0.0/16", "198.51.100.0/24",
                "203.0.113.0/24", "224.0.0.0/4", "240.0.0.0/4", "255.255.255.255/32",
                "::1/128", "fc00::/7", "fe80::/10", "ff00::/8"
        };
        for (String c : cidrs) privateIps.put(c);
        privateRule.put("ip", privateIps);
        privateRule.put("outboundTag", "direct");
        rules.put(privateRule);
        // QUIC blackhole (v4.5): UDP/443 (HTTP/3) is dropped so
        // browsers/apps fall back to TCP/TLS through the proxy
        // instead of QUIC paths that filtered networks cut, stall,
        // or use to bypass SNI-based handling. Private/LAN UDP/443
        // above stays direct; DNS (53) is handled before this.
        JSONObject quicRule = new JSONObject();
        quicRule.put("type", "field");
        quicRule.put("network", "udp");
        quicRule.put("port", "443");
        quicRule.put("outboundTag", "block");
        rules.put(quicRule);
        // Everything else through the proxy.
        JSONObject allRule = new JSONObject();
        allRule.put("type", "field");
        allRule.put("network", "tcp,udp");
        allRule.put("outboundTag", "proxy");
        rules.put(allRule);

        JSONObject routing = new JSONObject();
        routing.put("domainStrategy", "AsIs");
        routing.put("rules", rules);
        root.put("routing", routing);

        // Traffic stats (v4.5): read through the core's native
        // CoreController.queryAllOutboundTrafficStats() (verified
        // in libv2ray classes.jar via javap), which needs stats{}
        // plus policy.system outbound counters — kept below. No
        // gRPC api/dokodemo-door inbound is opened: that would
        // expose a control plane to every local app for numbers
        // the native call already returns in-process. Per-user
        // level stats were dropped (nobody reads them; pure
        // overhead). See parseTrafficStats for the wire format.
        root.put("stats", new JSONObject());
        JSONObject policy = new JSONObject();
        JSONObject system = new JSONObject();
        system.put("statsOutboundUplink", true);
        system.put("statsOutboundDownlink", true);
        policy.put("system", system);
        root.put("policy", policy);

        return root;
    }

    private static JSONObject sniffing() throws Exception {
        JSONObject s = new JSONObject();
        s.put("enabled", true);
        JSONArray dest = new JSONArray();
        dest.put("http");
        dest.put("tls");
        // No "quic": UDP/443 is blackholed above, so QUIC sniffing
        // could never produce a usable destination.
        s.put("destOverride", dest);
        // routeOnly OFF (v4.5): the sniffed domain replaces the
        // destination, so resolution happens through the proxy
        // (remote DNS) instead of trusting the possibly poisoned
        // local answer the app dialled. With routeOnly on, TUN
        // traffic kept the local-DNS IP and domain rules/DNS
        // handling never really applied to it.
        s.put("routeOnly", false);
        return s;
    }

    /**
     * Parse CoreController.queryAllOutboundTrafficStats() output:
     * "tag,direction,value;tag,direction,value;" where direction is
     * uplink|downlink. IMPORTANT: the native call RESETS the
     * counters it returns, so values are deltas since the last
     * query — the caller must accumulate. Returns tag -> {up, down}
     * bytes; empty map for null/empty/garbage input.
     */
    public static java.util.Map<String, long[]> parseTrafficStats(String raw) {
        java.util.Map<String, long[]> out = new java.util.HashMap<>();
        if (raw == null || raw.trim().isEmpty()) return out;
        for (String entry : raw.split(";")) {
            String[] parts = entry.trim().split(",");
            if (parts.length != 3) continue;
            long value;
            try {
                value = Long.parseLong(parts[2].trim());
            } catch (NumberFormatException e) {
                continue;
            }
            if (value < 0) continue;
            long[] pair = out.get(parts[0].trim());
            if (pair == null) {
                pair = new long[2];
                out.put(parts[0].trim(), pair);
            }
            if ("uplink".equals(parts[1].trim())) pair[0] += value;
            else if ("downlink".equals(parts[1].trim())) pair[1] += value;
        }
        return out;
    }

    /** {uplink, downlink} delta bytes for the "proxy" outbound. */
    public static long[] proxyTrafficDelta(String raw) {
        long[] pair = parseTrafficStats(raw).get("proxy");
        return pair == null ? new long[]{0, 0} : pair;
    }

    private static JSONObject simpleOutbound(String tag, String protocol) throws Exception {
        JSONObject o = new JSONObject();
        o.put("tag", tag);
        o.put("protocol", protocol);
        return o;
    }
}
