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
 * v4.2: ALL countries are kept. "locked" countries are premium /
 * default-browser gated in Firefox (only ~6 are free: US, DE, JP,
 * AU, AR, ZA + recommended/catch-all); they are shown with a lock
 * and can be tried explicitly, but auto mode tries free first.
 * Quarantined servers are kept flagged (country still listed) but
 * never used as candidates.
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
        public boolean locked = false;
        public boolean quarantined = false;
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
            boolean locked = c.optBoolean("locked", false);
            String code = c.optString("code", "");
            String name = c.optString("name", code);
            JSONArray cities = c.optJSONArray("cities");
            if (cities == null) continue;
            for (int j = 0; j < cities.length(); j++) {
                JSONArray servers = cities.getJSONObject(j).optJSONArray("servers");
                if (servers == null) continue;
                for (int k = 0; k < servers.length(); k++) {
                    JSONObject s = servers.getJSONObject(k);
                    String host = s.optString("hostname", "");
                    if (host.isEmpty()) continue;
                    Server srv = new Server();
                    srv.country = code;
                    srv.countryName = name;
                    srv.hostname = host;
                    srv.port = s.optInt("port", 2499);
                    srv.locked = locked;
                    srv.quarantined = s.optBoolean("quarantined", false);
                    out.add(srv);
                }
            }
        }
        return out;
    }

    public static List<Server> fetch() throws Exception {
        FirefoxAuth.Resp r = FirefoxAuth.httpRetry("servers", "GET", LIST_URL, null, null);
        // Status first: a non-JSON error body must not mask stage+code.
        if (r.code != 200) throw new FirefoxAuth.StageException("servers", r.code,
                FirefoxAuth.nonJsonDetail(r));
        List<Server> list;
        try {
            list = parse(r.body == null ? "" : r.body);
        } catch (Exception e) {
            throw new FirefoxAuth.StageException("servers", r.code,
                    FirefoxAuth.nonJsonDetail(r));
        }
        if (list.isEmpty()) throw new FirefoxAuth.StageException("servers", r.code,
                I18n.t("لیست خالی برگشت"));
        return list;
    }

    /** Filter by chosen country ("" = any), remembered server first.
     *  Auto: free (unlocked) servers first, locked as later fallback.
     *  Explicit country: only that country (locked included, tried
     *  as-is); empty if it has no usable server, so the caller can
     *  fail honestly instead of silently connecting elsewhere. */
    public static List<Server> candidates(List<Server> all, String country,
                                          String rememberedKey) {
        List<Server> out = new ArrayList<>();
        boolean explicit = country != null && !country.isEmpty();
        for (Server s : all) {
            if (s.quarantined) continue;
            if (!explicit || country.equalsIgnoreCase(s.country)) out.add(s);
        }
        if (!explicit) {
            // Stable partition: unlocked first, locked after.
            List<Server> free = new ArrayList<>(), locked = new ArrayList<>();
            for (Server s : out) (s.locked ? locked : free).add(s);
            out = free;
            out.addAll(locked);
        }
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

    /** Outcome of a grouped probe, with honest counts for UI/log/diag. */
    public static final class RankResult {
        /** Reachable servers fastest-first, then unprobed remainder. */
        public final List<Server> ranked;
        public final int probed;     // servers actually TCP-probed
        public final int total;      // candidates available
        public final int reachable;  // probed servers that answered
        public final int groups;     // probe groups actually run
        RankResult(List<Server> ranked, int probed, int total,
                   int reachable, int groups) {
            this.ranked = ranked; this.probed = probed; this.total = total;
            this.reachable = reachable; this.groups = groups;
        }
    }

    /**
     * Probe candidates in parallel groups of groupSize, fastest first.
     * v3.3: if a group yields fewer than minReachable answers, keep
     * probing the NEXT group (the old code stopped at the first 12, so
     * 8/12 reachable hid whether later servers worked) until
     * minReachable is met, candidates run out, or budgetMs expires.
     * Counts in the result are what was really probed, never assumed.
     */
    public static RankResult rankGrouped(List<Server> cands, int groupSize,
                                         int timeoutMs, long budgetMs,
                                         int minReachable) {
        long deadline = System.currentTimeMillis()
                + Math.max(budgetMs, timeoutMs + 1000L);
        List<Server> ok = new ArrayList<>();
        int probed = 0, groups = 0, next = 0;
        while (next < cands.size()) {
            if (groups > 0 && ok.size() >= minReachable) break;
            if (groups > 0 && System.currentTimeMillis() >= deadline) break;
            int count = Math.min(groupSize, cands.size() - next);
            List<Thread> threads = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                final Server s = cands.get(next + i);
                Thread t = new Thread(() -> probe(s, timeoutMs));
                t.setDaemon(true);
                threads.add(t);
                t.start();
            }
            long joinDeadline = Math.min(deadline,
                    System.currentTimeMillis() + timeoutMs + 1000L);
            for (Thread t : threads) {
                long wait = joinDeadline - System.currentTimeMillis();
                if (wait <= 0) break;
                try { t.join(wait); } catch (Exception ignored) {}
            }
            for (int i = 0; i < count; i++) {
                Server s = cands.get(next + i);
                probed++;
                if (s.probeMs >= 0) ok.add(s);
            }
            next += count;
            groups++;
            if (ok.size() >= minReachable) break;
        }
        ok.sort((a, b) -> Long.compare(a.probeMs, b.probeMs));
        int reachable = ok.size();
        // Unprobed remainder as fallback after probed-ok (probeMs stays
        // -1 for probed-dead, untouched for never-probed; callers that
        // only try probeMs>=0 simply skip both).
        for (int i = next; i < cands.size(); i++) ok.add(cands.get(i));
        return new RankResult(ok, probed, cands.size(), reachable, groups);
    }

    /** Probe in groups of n (continuing while few answer), fastest first. */
    public static List<Server> rank(List<Server> cands, int n, int timeoutMs) {
        return rankGrouped(cands, n, timeoutMs, 20000, 6).ranked;
    }

    /** Distinct countries {code,name} for UI picker (REC pseudo-
     *  country excluded; it is the automatic/recommended entry). */
    public static List<String[]> countries(List<Server> all) {
        List<String[]> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Server s : all) {
            if ("REC".equalsIgnoreCase(s.country)) continue;
            if (seen.add(s.country)) out.add(new String[]{s.country, s.countryName});
        }
        return out;
    }
}
