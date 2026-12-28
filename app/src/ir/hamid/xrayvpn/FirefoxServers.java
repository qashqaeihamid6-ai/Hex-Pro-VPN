package ir.hamid.xrayvpn;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

/**
 * Firefox VPN server list from Mozilla Remote Settings (public,
 * no auth): vpn-serverlist collection, same Firefox reads.
 * Free tier: locked countries and quarantined servers filtered out.
 * Probe ranking by TCP connect time; per-network remembered server
 * tried first (caller passes it).
 */
public final class FirefoxServers {

    public static final String LIST_URL =
            "https://firefox.settings.services.mozilla.com/v1/buckets/main"
            + "/collections/vpn-serverlist/records";

    public static final class Server {
        public String country = "";
        public String countryName = "";
        public String hostname = "";
        public int port = 2499;
        public long probeMs = -1;
        public String key() { return hostname + ":" + port; }
    }

    private FirefoxServers() {}

    public static List<Server> parse(String json) throws Exception {
        List<Server> out = new ArrayList<>();
        JSONArray data = new JSONObject(json).optJSONArray("data");
        if (data == null) return out;
        for (int i = 0; i < data.length(); i++) {
            JSONObject c = data.getJSONObject(i);
            if (c.optBoolean("locked", false)) continue;
            String code = c.optString("code", "");
            String name = c.optString("name", code);
            JSONArray cities = c.optJSONArray("cities");
            if (cities == null) continue;
            for (int j = 0; j < cities.length(); j++) {
                JSONArray servers = cities.getJSONObject(j).optJSONArray("servers");
                if (servers == null) continue;
                for (int k = 0; k < servers.length(); k++) {
                    JSONObject s = servers.getJSONObject(k);
                    if (s.optBoolean("quarantined", false)) continue;
                    String host = s.optString("hostname", "");
                    if (host.isEmpty()) continue;
                    Server srv = new Server();
                    srv.country = code;
                    srv.countryName = name;
                    srv.hostname = host;
                    srv.port = s.optInt("port", 2499);
                    out.add(srv);
                }
            }
        }
        return out;
    }

    public static List<Server> fetch() throws Exception {
        FirefoxAuth.Resp r = FirefoxAuth.http("GET", LIST_URL, null, null);
        if (r.code != 200) throw new Exception(
                I18n.t("لیست سرورهای فایرفاکس گرفته نشد (HTTP ") + r.code + ")");
        List<Server> list = parse(r.body);
        if (list.isEmpty()) throw new Exception(
                I18n.t("لیست سرورهای فایرفاکس خالی برگشت"));
        return list;
    }

    /** Filter by chosen country ("" = any), remembered server first. */
    public static List<Server> candidates(List<Server> all, String country,
                                          String rememberedKey) {
        List<Server> out = new ArrayList<>();
        for (Server s : all) {
            if (country == null || country.isEmpty()
                    || country.equalsIgnoreCase(s.country)) out.add(s);
        }
        if (out.isEmpty()) out.addAll(all);
        if (rememberedKey != null && !rememberedKey.isEmpty()) {
            for (int i = 0; i < out.size(); i++) {
                if (rememberedKey.equals(out.get(i).key())) {
                    out.add(0, out.remove(i));
                    break;
                }
            }
        }
        return out;
    }

    /** TCP probe; returns ms or -1. No data counted against quota. */
    public static long probe(Server s, int timeoutMs) {
        long t0 = System.currentTimeMillis();
        try (Socket sock = new Socket()) {
            sock.connect(new InetSocketAddress(s.hostname, s.port), timeoutMs);
            s.probeMs = System.currentTimeMillis() - t0;
            return s.probeMs;
        } catch (Exception e) {
            s.probeMs = -1;
            return -1;
        }
    }

    /** Probe up to n candidates in parallel-ish sequence, fastest first. */
    public static List<Server> rank(List<Server> cands, int n, int timeoutMs) {
        List<Server> probed = new ArrayList<>();
        List<Thread> threads = new ArrayList<>();
        int count = Math.min(n, cands.size());
        for (int i = 0; i < count; i++) {
            final Server s = cands.get(i);
            probed.add(s);
            Thread t = new Thread(() -> probe(s, timeoutMs));
            t.setDaemon(true);
            threads.add(t);
            t.start();
        }
        for (Thread t : threads) {
            try { t.join(timeoutMs + 1000); } catch (Exception ignored) {}
        }
        List<Server> ok = new ArrayList<>();
        for (Server s : probed) if (s.probeMs >= 0) ok.add(s);
        ok.sort((a, b) -> Long.compare(a.probeMs, b.probeMs));
        // Unprobed remainder as fallback after probed-ok.
        for (int i = count; i < cands.size(); i++) ok.add(cands.get(i));
        return ok;
    }

    /** Distinct free countries {code,name} for UI picker. */
    public static List<String[]> countries(List<Server> all) {
        List<String[]> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Server s : all) {
            if (seen.add(s.country)) out.add(new String[]{s.country, s.countryName});
        }
        return out;
    }
}
