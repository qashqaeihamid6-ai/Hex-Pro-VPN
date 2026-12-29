package ir.hamid.xrayvpn;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Builds the full Xray JSON config around a user-supplied outbound.
 * No geoip/geosite rules are used, so the geo data files are not needed.
 */
public class ConfigBuilder {

    public static final int SOCKS_PORT = 10808;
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
        // Loopback-only bind: the SOCKS inbound is never reachable
        // from the LAN/Wi-Fi. Auth stays "noauth" on purpose: every
        // client of this port (NetUtil probes, Firefox control-plane,
        // UI checks — other files) speaks a no-auth SOCKS greeting,
        // so adding credentials here alone would break the chain.
        // Residual exposure is local apps on the device while the
        // VPN runs; closing that needs auth in all clients at once.
        socks.put("listen", "127.0.0.1");
        socks.put("port", SOCKS_PORT);
        socks.put("protocol", "socks");
        JSONObject socksSettings = new JSONObject();
        socksSettings.put("auth", "noauth");
        socksSettings.put("udp", true);
        socks.put("settings", socksSettings);
        socks.put("sniffing", sniffing());
        inbounds.put(socks);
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

        root.put("stats", new JSONObject());
        JSONObject policy = new JSONObject();
        JSONObject levels = new JSONObject();
        JSONObject level0 = new JSONObject();
        level0.put("statsUserUplink", true);
        level0.put("statsUserDownlink", true);
        levels.put("0", level0);
        policy.put("levels", levels);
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
        dest.put("quic");
        s.put("destOverride", dest);
        s.put("routeOnly", true);
        return s;
    }

    private static JSONObject simpleOutbound(String tag, String protocol) throws Exception {
        JSONObject o = new JSONObject();
        o.put("tag", tag);
        o.put("protocol", protocol);
        return o;
    }
}
