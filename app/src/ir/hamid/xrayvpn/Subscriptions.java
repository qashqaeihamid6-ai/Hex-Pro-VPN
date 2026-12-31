package ir.hamid.xrayvpn;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * v5.0 Xray subscription management (pure logic, unit-tested).
 *
 * The owner supplied three public subscription links; they ship as
 * the defaults and are fully user-editable/removable in the
 * Profiles tab. Links 1 and 2 are mirrors of the same list, so
 * merging dedupes by exact config link and a profile keeps the
 * first source that provided it.
 *
 * Refresh semantics (see SubUpdater): every refresh fetches ALL
 * configured subscriptions together. Profiles fetched from a
 * subscription carry that URL in Profile.source; manual profiles
 * have an empty source and are never touched by a refresh. A
 * subscription that fails to fetch keeps its old profiles; a
 * removed subscription's profiles are dropped on the next refresh.
 */
public final class Subscriptions {

    /** v5.0 default replaced in v5.1 (migration removes it). */
    public static final String OLD_SHATAK =
            "https://raw.githubusercontent.com/ShatakVPN/ConfigForge-V2Ray/main/configs/light.txt";

    /** Owner-supplied default subscriptions (public links). */
    public static final String[] DEFAULTS = {
            "https://raw.githubusercontent.com/morpheusadam/v2ray-config/main/subs/bundles/top.txt",
            "https://cdn.jsdelivr.net/gh/morpheusadam/v2ray-config@main/subs/bundles/top.txt",
            "https://troll-hstam-zs-tkq.teresa-98.workers.dev/feed/MJ2QA88V#%E2%9A%A1%40ZEUS_PANEL_BOT",
            "https://sfzvijeruzms.teresa-98.workers.dev/feed/T1FDG4DY#%E2%9A%A1%40ZEUS_PANEL_BOT",
    };

    /**
     * v5.1 migration: if the old ShatakVPN default is still in the
     * stored list (untouched), replace it with the two new Zeus
     * defaults. A list the user already customised (Shatak removed
     * by hand) is left exactly as-is.
     */
    public static List<String> migrateV51(List<String> current) {
        List<String> cur = clean(current);
        if (!cur.contains(OLD_SHATAK)) return cur;
        List<String> out = new ArrayList<>();
        for (String u : cur) if (!OLD_SHATAK.equals(u)) out.add(u);
        // v5.2: add ONLY the two Zeus feeds. The old code re-added
        // every default, resurrecting morpheusadam links a user
        // had deliberately removed while keeping ShatakVPN.
        for (int i = 2; i < DEFAULTS.length; i++) {
            if (!out.contains(DEFAULTS[i])) out.add(DEFAULTS[i]);
        }
        return clean(out);
    }

    // v5.2 fetch policy (pure, tested; SubUpdater executes it):
    // through the tunnel SOCKS first when an engine is running
    // (the app is excluded from its own TUN, so direct would hit
    // the filtered network), direct fallback, strict timeouts.
    // Before: 15s+20s per route, subscriptions fetched one by
    // one, and the ping phase awaited without any timeout -- a
    // single hung delay-test wedged REFRESHING forever and every
    // later auto/manual update silently never ran.
    public static final int FETCH_CONNECT_MS = 8000;
    public static final int FETCH_READ_MS = 12000;
    /** Whole-refresh fetch budget (all subs, parallel). */
    public static final long FETCH_BUDGET_MS = 60000;
    /** Whole ping-phase budget; unfinished configs stay untested. */
    public static final long PING_BUDGET_MS = 60000;
    /** true = via tunnel SOCKS, false = direct, in try order. */
    public static boolean[] fetchRoutes(boolean viaTunnel) {
        return viaTunnel ? new boolean[]{true, false}
                         : new boolean[]{false};
    }

    /** Cap fetched configs per subscription (abuse/typo guard). */
    public static final int MAX_PER_SUB = 300;
    /** Cap configured subscriptions. */
    public static final int MAX_SUBS = 20;

    private Subscriptions() {}

    /** Trimmed URL, or "" when not a usable https subscription. */
    public static String normalizeUrl(String raw) {
        if (raw == null) return "";
        String u = raw.trim();
        if (u.length() > 2048) return "";
        String lower = u.toLowerCase(Locale.US);
        if (!lower.startsWith("https://")) return "";
        String rest = u.substring(8);
        if (rest.isEmpty() || rest.indexOf(' ') >= 0
                || rest.indexOf('\n') >= 0) return "";
        String host = rest.split("[/?#]")[0];
        if (host.isEmpty() || host.indexOf('.') < 0) return "";
        return u;
    }

    public static boolean isValidUrl(String raw) {
        return !normalizeUrl(raw).isEmpty();
    }

    /** Valid, de-duplicated (exact), order-preserving, capped. */
    public static List<String> clean(List<String> urls) {
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (urls != null) {
            for (String u : urls) {
                String n = normalizeUrl(u);
                if (!n.isEmpty() && seen.add(n)) out.add(n);
                if (out.size() >= MAX_SUBS) break;
            }
        }
        return out;
    }

    public static List<String> defaults() {
        List<String> out = new ArrayList<>();
        for (String d : DEFAULTS) out.add(d);
        return clean(out);
    }

    /** Short display label: host + last path segment. */
    public static String label(String url) {
        String u = normalizeUrl(url);
        if (u.isEmpty()) return url == null ? "" : url;
        String rest = u.substring(8);
        String host = rest.split("[/?#]")[0];
        String path = rest.substring(host.length());
        int q = path.indexOf('?');
        if (q >= 0) path = path.substring(0, q);
        String[] parts = path.split("/");
        String last = parts.length > 0 ? parts[parts.length - 1] : "";
        // github raw / jsdelivr gh paths: show owner/repo when present
        if (parts.length >= 3 && !parts[1].isEmpty()
                && !parts[2].isEmpty()) {
            return parts[1] + "/" + parts[2].replace("@main", "")
                    + (last.isEmpty() ? "" : " · " + last);
        }
        return host + (last.isEmpty() ? "" : " · " + last);
    }

    /**
     * Extract share links from a subscription body: plain lines
     * (comments/blank lines skipped) or a base64 blob. Invalid
     * links are dropped by LinkParser validation in merge().
     */
    public static List<String> extractLinks(String body) {
        List<String> out = new ArrayList<>();
        if (body == null) return out;
        String text = body;
        if (!text.contains("://")) {
            try {
                String b64 = text.trim().replace('+', '-')
                        .replace('/', '_').replaceAll("\\s", "");
                while (b64.length() % 4 != 0) b64 += "=";
                text = new String(Compat.b64UrlDecode(b64),
                        StandardCharsets.UTF_8);
            } catch (Exception ignored) {
                return out;
            }
        }
        String normalized = text.replaceAll(
                "(?i)\\s+(?=(?:vless|vmess|trojan|ss|socks)://)", "\n");
        Set<String> seen = new HashSet<>();
        for (String line : normalized.split("\\r?\\n")) {
            String link = line.trim();
            if (link.startsWith("#")) continue;
            if (!LinkParser.isShareLink(link)) continue;
            if (seen.add(link)) out.add(link);
            if (out.size() >= MAX_PER_SUB) break;
        }
        return out;
    }

    /** Result of one merge pass. */
    public static final class Merge {
        public final List<Profile> profiles;
        public final int added;
        public final int removed;
        public final int keptFromFailed;

        Merge(List<Profile> p, int a, int r, int k) {
            profiles = p; added = a; removed = r; keptFromFailed = k;
        }
    }

    /**
     * Merge fetched subscription bodies into the profile list.
     *
     * @param existing   current profiles (manual + sub-sourced)
     * @param configured subscription URLs currently configured
     * @param fetched    url -> body for subscriptions that fetched OK
     *                   (absent = fetch failed, keep its old profiles)
     */
    public static Merge merge(List<Profile> existing,
                              List<String> configured,
                              Map<String, String> fetched) {
        List<String> subs = clean(configured);
        Set<String> configuredSet = new HashSet<>(subs);
        Map<String, List<String>> freshByUrl = new LinkedHashMap<>();
        if (fetched != null) {
            for (String url : subs) {
                String body = fetched.get(url);
                if (body != null) freshByUrl.put(url, extractLinks(body));
            }
        }

        List<Profile> out = new ArrayList<>();
        Set<String> linksInOut = new HashSet<>();
        Map<String, Profile> oldByLink = new HashMap<>();
        int removed = 0, keptFromFailed = 0;

        // 1) Manual profiles first: never touched, win dedupe.
        // 2) Profiles from a configured sub whose fetch FAILED:
        //    keep (a network hiccup must not empty the list).
        //    Profiles from removed/succeeded subs are dropped here
        //    and (for succeeded) re-added fresh below.
        if (existing != null) {
            for (Profile p : existing) {
                if (p == null || p.link == null) continue;
                oldByLink.put(p.link, p);
                String source = p.source == null ? "" : p.source;
                if (source.isEmpty()) {
                    if (linksInOut.add(p.link)) out.add(p);
                } else if (configuredSet.contains(source)
                        && !freshByUrl.containsKey(source)) {
                    if (linksInOut.add(p.link)) {
                        out.add(p);
                        keptFromFailed++;
                    }
                } else {
                    removed++;
                }
            }
        }

        // 3) Fresh configs, in configured order (mirror first wins).
        //    A link that already existed keeps its measured ping.
        int added = 0;
        for (Map.Entry<String, List<String>> e : freshByUrl.entrySet()) {
            for (String link : e.getValue()) {
                if (!linksInOut.add(link)) continue;
                String name;
                try {
                    name = LinkParser.parse(link).name;
                } catch (Exception bad) {
                    linksInOut.remove(link);
                    continue;
                }
                Profile old = oldByLink.get(link);
                Profile p = new Profile(name, link,
                        old != null ? old.ping : -1);
                p.source = e.getKey();
                out.add(p);
                added++;
            }
        }
        return new Merge(out, added, removed, keptFromFailed);
    }

    /** Result of sortAndPrune: kept profiles + deleted count. */
    public static final class Pruned {
        public final List<Profile> profiles;
        public final int deletedNoPing;
        Pruned(List<Profile> p, int d) { profiles = p; deletedNoPing = d; }
    }

    /**
     * v5.1: after a ping run, sort subscription configs by ping
     * ascending and delete subscription configs that did not ping
     * (ping == -2, tested with no response). Manual profiles are
     * NEVER deleted and keep their relative order first; untested
     * subscription configs (ping == -1, e.g. beyond the ping cap)
     * are kept after the sorted ones, not deleted unproven.
     */
    public static Pruned sortAndPrune(List<Profile> profiles) {
        List<Profile> manual = new ArrayList<>();
        List<Profile> pinged = new ArrayList<>();
        List<Profile> untested = new ArrayList<>();
        int deleted = 0;
        if (profiles != null) {
            for (Profile p : profiles) {
                if (p == null) continue;
                boolean sub = p.source != null && !p.source.isEmpty();
                if (!sub) manual.add(p);
                else if (p.ping > 0) pinged.add(p);
                else if (p.ping == -2) deleted++;
                else untested.add(p);
            }
        }
        pinged.sort((a, b) -> Long.compare(a.ping, b.ping));
        List<Profile> out = new ArrayList<>(manual);
        out.addAll(pinged);
        out.addAll(untested);
        return new Pruned(out, deleted);
    }

    /** Best (lowest positive ping) profile link, or null. */
    public static String bestLink(List<Profile> profiles) {
        String best = null;
        long bestPing = Long.MAX_VALUE;
        if (profiles != null) {
            for (Profile p : profiles) {
                if (p != null && p.ping > 0 && p.ping < bestPing) {
                    bestPing = p.ping;
                    best = p.link;
                }
            }
        }
        return best;
    }

    /**
     * Should the best-ping profile become the selection? Yes when
     * nothing is selected, the selection vanished, or the current
     * selection is itself subscription-sourced (auto-managed).
     * A manually chosen manual profile is never overridden.
     */
    public static boolean shouldSelectBest(List<Profile> profiles,
                                           String selectedLink) {
        if (profiles == null || profiles.isEmpty()) return false;
        if (selectedLink == null || selectedLink.isEmpty()) return true;
        for (Profile p : profiles) {
            if (selectedLink.equals(p.link)) {
                return p.source != null && !p.source.isEmpty();
            }
        }
        return true; // selected profile no longer exists
    }
}
