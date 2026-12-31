package ir.hamid.xrayvpn;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * WARP faster-connect state (v4.6): warm cache + transport history.
 *
 * Pure logic (peer candidates, TTL, backoff, transport order,
 * assigned-endpoint parsing) is static and unit-testable; storage
 * lives in its own SharedPreferences file ("hamid_warm") so this
 * never conflicts with Store.java. A warm entry is saved only on a
 * data-plane-verified connect and ranked by time-to-verified-exit,
 * never by bare ping: a gateway can handshake fast and still carry
 * no traffic (CONNECT-IP is bound to the registration edge).
 */
public final class WarpFast {

    public static final String PREFS = "hamid_warm";
    /** Warm entries older than this are not trusted blindly. */
    public static final long TTL_MS = 30L * 60L * 1000L;
    /** H2-win backoff steps (Hiddify idea): each consecutive H2 win
     *  lengthens the head start H3/WG get next time, so the app
     *  does not get permanently stuck on slow H2; an H3/WG win
     *  resets the streak. */
    static final long[] H2_BACKOFF_MS = {1000, 10000, 30000, 300000, 600000};

    /** Fixed short peer list (research doc section 2.1): MASQUE
     *  gateways + H2 port fallbacks 4443/8095/8443 + IPv6. Dialled
     *  with --peer, this skips the core's 297-gateway scan. */
    public static final String[] FIXED_PEERS = {
            "162.159.198.2:443",
            "162.159.198.3:443",
            "162.159.199.2:443",
            "162.159.198.2:4443",
            "162.159.198.2:8095",
            "162.159.198.2:8443",
            "[2606:4700:103::2]:443",
    };

    private WarpFast() {}

    public static final class Warm {
        public final String peer;
        public final String sni;
        public final String transport; // h2|h3|wg
        public final long tsMs;
        public final long ttfeMs;

        Warm(String peer, String sni, String transport, long tsMs, long ttfeMs) {
            this.peer = peer == null ? "" : peer;
            this.sni = sni == null ? "" : sni;
            this.transport = transport == null ? "" : transport;
            this.tsMs = tsMs;
            this.ttfeMs = ttfeMs;
        }

        public boolean fresh(long nowMs) {
            return ScanPlan.isValidPeer(peer) && tsMs > 0
                    && nowMs - tsMs >= 0 && nowMs - tsMs < TTL_MS;
        }
    }

    // ---- pure logic ----

    /**
     * Parse one identity-file line for assigned_endpoint. The core
     * stores the registration peer host only, port stripped
     * (account.rs endpoint_from: rsplit_once(':')), e.g.
     * assigned_endpoint = "162.159.197.2". Returns "host:443" /
     * "[v6]:443", or null. Only an IP literal is accepted, so a
     * damaged/hostile identity file can never inject a peer arg.
     * Callers must scan line-by-line and never log the file: it
     * also holds the device keys.
     */
    public static String parseAssignedLine(String line) {
        if (line == null) return null;
        String l = line.trim();
        if (!l.startsWith("assigned_endpoint")) return null;
        int eq = l.indexOf('=');
        if (eq < 0) return null;
        String v = l.substring(eq + 1).trim();
        if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) {
            v = v.substring(1, v.length() - 1).trim();
        }
        return peerWithDefaultPort(v);
    }

    /** "1.2.3.4" -> "1.2.3.4:443"; "1.2.3.4:8443" kept; bare IPv6
     *  -> "[v6]:443"; anything non-IP -> null. */
    public static String peerWithDefaultPort(String host) {
        if (host == null) return null;
        String h = host.trim();
        if (h.isEmpty()) return null;
        if (ScanPlan.isValidPeer(h)) return h;
        if (h.matches("\\d{1,3}(\\.\\d{1,3}){3}")) {
            for (String octet : h.split("\\.")) {
                if (Integer.parseInt(octet) > 255) return null;
            }
            return h + ":443";
        }
        String bare = h.startsWith("[") && h.endsWith("]")
                ? h.substring(1, h.length() - 1) : h;
        if (bare.contains(":") && bare.matches("[0-9a-fA-F:]+")) {
            String p = "[" + bare + "]:443";
            return ScanPlan.isValidPeer(p) ? p : null;
        }
        return null;
    }

    /**
     * Ordered, deduped peer candidates: registration-assigned
     * endpoint first (CONNECT-IP is bound to that edge), then the
     * fixed short list; anything in {@code exclude} (warm /
     * remembered peer, already staged) is dropped.
     */
    public static List<String> peerCandidates(String assignedPeer,
                                              List<String> exclude) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (ScanPlan.isValidPeer(assignedPeer)) out.add(assignedPeer.trim());
        for (String p : FIXED_PEERS) out.add(p);
        if (exclude != null) {
            for (String e : exclude) {
                if (e != null) out.remove(e.trim());
            }
        }
        return new ArrayList<>(out);
    }

    /** Backoff owed before H2 leads again after {@code streak}
     *  consecutive H2 wins (0 = H2 may lead at once). */
    public static long h2BackoffMs(int streak) {
        if (streak <= 0) return 0;
        return H2_BACKOFF_MS[Math.min(streak - 1, H2_BACKOFF_MS.length - 1)];
    }

    /**
     * Transport order for peer-first stages on this network.
     * Speed order is wg/h3 before h2 where UDP has worked; h2
     * leads where only it has worked (filtered networks, the
     * proven Irancell case) — unless the H2 backoff is still
     * running, in which case h3 gets a short head start first so
     * a network that healed is noticed. No history: mobile data
     * leads h2 (field evidence), Wi-Fi/fixed leads h3 (speed).
     */
    public static List<String> transportOrder(String netKey, String lastWin,
                                              int h2Streak, long lastH2WinMs,
                                              long nowMs) {
        List<String> order = new ArrayList<>();
        boolean udpWorked = "h3".equals(lastWin) || "wg".equals(lastWin);
        boolean backoffRunning = h2Streak > 0 && lastH2WinMs > 0
                && nowMs - lastH2WinMs < h2BackoffMs(h2Streak);
        if (udpWorked || backoffRunning) {
            order.add("h3"); order.add("h2");
        } else if ("h2".equals(lastWin) || "mobile".equals(netKey)) {
            order.add("h2"); order.add("h3");
        } else {
            order.add("h3"); order.add("h2");
        }
        return order;
    }

    // ---- storage (own prefs file; keys per netKey) ----

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static Warm load(Context ctx, String netKey) {
        try {
            SharedPreferences p = prefs(ctx);
            String k = "_" + (netKey == null ? "" : netKey);
            return new Warm(p.getString("peer" + k, ""),
                    p.getString("sni" + k, ""),
                    p.getString("transport" + k, ""),
                    p.getLong("ts" + k, 0),
                    p.getLong("ttfe" + k, -1));
        } catch (Exception e) {
            return new Warm("", "", "", 0, -1);
        }
    }

    /** Save a verified winner. A slower verified exit does not
     *  evict a fresh faster entry for a different peer: ranking is
     *  by time-to-verified, not by recency alone. Same peer always
     *  refreshes the timestamp. */
    public static void saveVerified(Context ctx, String netKey, String peer,
                                    String sni, String transport,
                                    long ttfeMs, long nowMs) {
        if (!ScanPlan.isValidPeer(peer)) return;
        try {
            Warm old = load(ctx, netKey);
            if (old.fresh(nowMs) && !old.peer.equals(peer.trim())
                    && old.ttfeMs > 0 && ttfeMs > old.ttfeMs) {
                return;
            }
            String k = "_" + (netKey == null ? "" : netKey);
            prefs(ctx).edit()
                    .putString("peer" + k, peer.trim())
                    .putString("sni" + k, sni == null ? "" : sni.trim())
                    .putString("transport" + k,
                            transport == null ? "" : transport.trim())
                    .putLong("ts" + k, nowMs)
                    .putLong("ttfe" + k, ttfeMs)
                    .apply();
        } catch (Exception ignored) {
        }
    }

    public static String lastWinTransport(Context ctx, String netKey) {
        try {
            return prefs(ctx).getString(
                    "win_" + (netKey == null ? "" : netKey), "");
        } catch (Exception e) {
            return "";
        }
    }

    public static int h2Streak(Context ctx, String netKey) {
        try {
            return prefs(ctx).getInt(
                    "h2streak_" + (netKey == null ? "" : netKey), 0);
        } catch (Exception e) {
            return 0;
        }
    }

    public static long lastH2WinMs(Context ctx, String netKey) {
        try {
            return prefs(ctx).getLong(
                    "h2win_" + (netKey == null ? "" : netKey), 0);
        } catch (Exception e) {
            return 0;
        }
    }

    /** Record which transport actually carried verified traffic:
     *  H2 extends its backoff streak, H3/WG resets it. */
    public static void recordWin(Context ctx, String netKey,
                                 String transport, long nowMs) {
        if (transport == null || transport.isEmpty()) return;
        try {
            String k = "_" + (netKey == null ? "" : netKey);
            SharedPreferences.Editor e = prefs(ctx).edit()
                    .putString("win" + k, transport);
            if ("h2".equals(transport)) {
                e.putInt("h2streak" + k, h2Streak(ctx, netKey) + 1)
                        .putLong("h2win" + k, nowMs);
            } else if ("h3".equals(transport) || "wg".equals(transport)) {
                e.putInt("h2streak" + k, 0);
            }
            e.apply();
        } catch (Exception ignored) {
        }
    }
}
