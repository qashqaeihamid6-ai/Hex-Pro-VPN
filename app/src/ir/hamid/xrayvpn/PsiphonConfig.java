package ir.hamid.xrayvpn;

import java.util.ArrayList;
import java.util.List;

/**
 * Psiphon speed overlay (v3.0), laid over the Aether core's generated
 * Psiphon config via --psiphon-config (flag verified in Aether v2.5.0
 * cli.rs; overlay keys replace generated ones in psiphon.rs
 * build_config_in, except DataRoot/ports/notices/region forced after).
 *
 * Why: the generated config omits ServerEntrySignaturePublicKey, so
 * every server tunnel-core discovers after connecting is discarded
 * ("DSLStoreServerEntry ... VerifySignature ... missing public key")
 * and the candidate pool never improves — each connect starts from
 * the shipped list. The key below is Psiphon's public half (not a
 * secret/credential), byte-identical in independent open-source
 * clients (WhiteAestherMobile commit 58fe4ca; MSN-GUARD commit
 * ee49556). InitialLimitTunnelProtocols makes the first candidates
 * try fronted-meek (CDN) first — the paths that survive Iranian DPI —
 * then the full protocol list takes over. Idea of ranking connection
 * methods per network follows MLM VPN (mlmvpn/mlmvpn_android,
 * GPL-3.0); no code taken. See assets/licenses/MLM-IDEA-CREDIT.txt.
 *
 * v4.9 (shirokhorshid-android ideas only, GPL-3.0, no code copied;
 * see assets/licenses/SHIROKHORSHID-IDEA-CREDIT.txt): user-selectable
 * tunnel protocol preference and parallel connection workers
 * ("Beast Mode"). Protocol names are exactly the ones the bundled
 * Aether core itself offers (psiphon.rs NON_INPROXY_PROTOCOLS /
 * CHAINED_PROTOCOLS, verified in research/aether): SSH, OSSH,
 * TLS-OSSH, UNFRONTED-MEEK-*, QUIC-OSSH, SHADOWSOCKS-OSSH,
 * FRONTED-MEEK-* (incl. CDN/HTTP/QUIC variants). Inproxy/WebRTC is
 * NOT offered: the Aether core pins the Inproxy selection
 * probabilities to 0 and ships no broker specs, so selecting it
 * could only fail — the UI says so honestly instead of faking it.
 * ConnectionWorkerPoolSize is a real tunnel-core config key
 * (verified in the bundled core binary): how many connection
 * attempts run in parallel. 0/omitted = core default.
 */
public final class PsiphonConfig {

    /** Psiphon server-entry signature public key (ed25519, base64). */
    public static final String SERVER_ENTRY_SIGNATURE_KEY =
            "sHuUVTWaRyh5pZwy4UguSgkwmBe0EHtJJkoF5WrxmvA=";

    /** Built-in CDN fronting sets, Iran-prioritised (Akamai first:
     *  Lantern/Psiphon in-country data shows Akamai fronting works
     *  best in Iran, often with empty SNI). Names verified in
     *  Aether cli.rs --psiphon-cdn-sets help. */
    public static final String CDN_SETS =
            "psiphon-akamai,cloudflare,fastly,curated-fronting";

    /** Iran-validated fronting SNIs (Lantern radiance PR citing
     *  Psiphon ops data). NOTE: --psiphon-cdn-sni only applies with
     *  own --psiphon-cdn-ips; built-in sets carry curated edges, so
     *  this list is kept for a future own-IP stage and documented
     *  here rather than passed where the core would ignore it. */
    public static final String[] CDN_SNI_IRAN = {
            "snapp.ir", "digikala.com", "aparat.com", "varzesh3.com",
            "bmi.ir", "python.org", "pypi.org", "files.pythonhosted.org",
            "registry.npmjs.org", "go.microsoft.com", "google.com",
    };

    /** MASQUE alternate SNIs: ws.chatgpt.com (UAC log evidence,
     *  v2.9.2) and www.chess.com (field intel 2026-12-28: MCI,
     *  MASQUE H2, all IPv6 gateways answered). */
    public static final String[] MASQUE_SNIS = {
            "ws.chatgpt.com", "www.chess.com",
    };

    /** Every protocol the bundled core offers, in the core's own
     *  order (psiphon.rs NON_INPROXY_PROTOCOLS). */
    public static final String[] ALL_PROTOCOLS = {
            "SSH", "OSSH", "TLS-OSSH",
            "UNFRONTED-MEEK-OSSH", "UNFRONTED-MEEK-HTTPS-OSSH",
            "UNFRONTED-MEEK-SESSION-TICKET-OSSH",
            "QUIC-OSSH", "SHADOWSOCKS-OSSH",
            "FRONTED-MEEK-OSSH", "FRONTED-MEEK-CDN-OSSH",
            "FRONTED-MEEK-HTTP-OSSH", "FRONTED-MEEK-CDN-HTTP-OSSH",
            "FRONTED-MEEK-QUIC-OSSH", "FRONTED-MEEK-CDN-QUIC-OSSH",
    };

    /** Protocol preference groups {key, Persian label, Persian hint}.
     *  A single protocol is stored as "proto:<NAME>". "auto" keeps
     *  the v3.0 behaviour (fronted-meek first, then the core's own
     *  shape list decides). */
    public static final String[][] PROTOCOL_GROUPS = {
            {"auto", "خودکار (سریع‌ترین مسیر موجود)",
                    "اول meek فرانت‌شده، بعد بقیه‌ی پروتکل‌ها"},
            {"fronted", "فرانت‌شده (CDN / meek)",
                    "از پشت CDN رد می‌شود؛ معمولاً بهترین گزینه در ایران"},
            {"unfronted", "meek مستقیم (بدون فرانت)",
                    "meek بدون CDN واسط"},
            {"direct", "مستقیم (SSH / OSSH / TLS / Shadowsocks)",
                    "بدون meek؛ روی بعضی شبکه‌ها سریع‌تر است"},
            {"quic", "QUIC (UDP)",
                    "فقط سایفون مستقیم؛ در حالت زنجیره‌ای با وارپ کار نمی‌کند"},
            {"all", "همه‌ی پروتکل‌ها",
                    "فهرست کامل، به ترتیب خود هسته"},
    };

    /** Beast Mode worker ceiling: beyond ~32 parallel attempts the
     *  phone/network just thrashes; the slider stops here. */
    public static final int MAX_WORKERS = 32;

    private PsiphonConfig() {
    }

    /** True for modes that run Psiphon inside/alongside the core. */
    public static boolean usesPsiphon(String mode) {
        return "psiphon".equals(mode) || "psiphon-warp".equals(mode)
                || "warp-psiphon".equals(mode);
    }

    /** True when Psiphon itself is dialled through an upstream proxy
     *  (psiphon-warp: inside MASQUE), so only TCP protocols can run.
     *  warp-psiphon dials Psiphon directly first, so UDP is fine. */
    public static boolean tcpOnly(String mode) {
        return "psiphon-warp".equals(mode);
    }

    public static boolean isKnownProtocol(String name) {
        if (name == null) return false;
        for (String p : ALL_PROTOCOLS) if (p.equals(name)) return true;
        return false;
    }

    /** UDP-carrying protocols (cannot ride a TCP upstream proxy). */
    public static boolean isUdpProtocol(String name) {
        return name != null && name.contains("QUIC");
    }

    /** Normalise a stored preference; unknown values fall back to
     *  "auto" so a corrupt/legacy pref can never wedge connecting. */
    public static String normalizePref(String pref) {
        if (pref == null) return "auto";
        String p = pref.trim();
        for (String[] g : PROTOCOL_GROUPS) if (g[0].equals(p)) return p;
        if (p.startsWith("proto:") && isKnownProtocol(p.substring(6))) {
            return p;
        }
        return "auto";
    }

    /** Persian display label for a preference value. */
    public static String prefLabelFa(String pref) {
        String p = normalizePref(pref);
        for (String[] g : PROTOCOL_GROUPS) if (g[0].equals(p)) return g[1];
        return p.substring(6); // single protocol name, shown as-is
    }

    /** Raw protocol list for a group key (before TCP filtering). */
    private static String[] groupProtocols(String group) {
        switch (group) {
            case "fronted":
                return new String[]{
                        "FRONTED-MEEK-CDN-OSSH", "FRONTED-MEEK-OSSH",
                        "FRONTED-MEEK-CDN-HTTP-OSSH",
                        "FRONTED-MEEK-HTTP-OSSH",
                        "FRONTED-MEEK-CDN-QUIC-OSSH",
                        "FRONTED-MEEK-QUIC-OSSH"};
            case "unfronted":
                return new String[]{
                        "UNFRONTED-MEEK-HTTPS-OSSH",
                        "UNFRONTED-MEEK-OSSH",
                        "UNFRONTED-MEEK-SESSION-TICKET-OSSH"};
            case "direct":
                return new String[]{
                        "TLS-OSSH", "OSSH", "SSH", "SHADOWSOCKS-OSSH"};
            case "quic":
                return new String[]{
                        "QUIC-OSSH", "FRONTED-MEEK-QUIC-OSSH",
                        "FRONTED-MEEK-CDN-QUIC-OSSH"};
            case "all":
                return ALL_PROTOCOLS.clone();
            default:
                return new String[0]; // auto: core shape decides
        }
    }

    /**
     * Effective LimitTunnelProtocols for a preference + mode.
     * Empty for "auto" (no override; the core's shape list stands,
     * with fronted-meek-first as the initial phase). UDP protocols
     * are dropped in TCP-only chained mode; if that empties the
     * list (QUIC-only pick inside MASQUE) we fall back to the
     * fronted TCP set rather than handing the core an empty list
     * it would reject — {@link #fellBack} reports that case so the
     * service can log it honestly.
     */
    public static List<String> protocolsFor(String pref, String mode) {
        String p = normalizePref(pref);
        List<String> out = new ArrayList<>();
        if ("auto".equals(p)) return out;
        String[] raw = p.startsWith("proto:")
                ? new String[]{p.substring(6)}
                : groupProtocols(p);
        for (String name : raw) {
            if (tcpOnly(mode) && isUdpProtocol(name)) continue;
            if (!out.contains(name)) out.add(name);
        }
        if (out.isEmpty()) {
            for (String name : groupProtocols("fronted")) {
                if (!isUdpProtocol(name)) out.add(name);
            }
        }
        return out;
    }

    /** True when the pick cannot run in this mode and the fronted
     *  TCP fallback was substituted (QUIC pick + psiphon-warp). */
    public static boolean fellBack(String pref, String mode) {
        String p = normalizePref(pref);
        if ("auto".equals(p) || !tcpOnly(mode)) return false;
        String[] raw = p.startsWith("proto:")
                ? new String[]{p.substring(6)}
                : groupProtocols(p);
        for (String name : raw) if (!isUdpProtocol(name)) return false;
        return raw.length > 0;
    }

    /** Clamp a worker count: 0 = core default, 1..MAX_WORKERS. */
    public static int normalizeWorkers(int workers) {
        if (workers <= 0) return 0;
        return Math.min(workers, MAX_WORKERS);
    }

    private static String jsonArray(List<String> items) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append('"').append(items.get(i)).append('"');
        }
        return sb.append(']').toString();
    }

    /** Back-compat overlay (auto preference, core-default workers). */
    public static String overlayJson(String mode) {
        return overlayJson(mode, "auto", 0);
    }

    /**
     * Overlay JSON for one mode + protocol preference + workers.
     * Auto keeps the v3.0 fronted-meek-first initial phase and does
     * not override LimitTunnelProtocols. A manual pick overrides
     * LimitTunnelProtocols (the overlay is applied after the core
     * sets its shape list, so this wins) and seeds the initial
     * phase with the head of the picked list. Workers > 0 set
     * ConnectionWorkerPoolSize (parallel connection attempts).
     */
    public static String overlayJson(String mode, String pref, int workers) {
        List<String> limit = protocolsFor(pref, mode);
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"ServerEntrySignaturePublicKey\":\"")
                .append(SERVER_ENTRY_SIGNATURE_KEY).append('"');
        if (!limit.isEmpty()) {
            sb.append(",\"LimitTunnelProtocols\":").append(jsonArray(limit));
            List<String> initial = new ArrayList<>(
                    limit.subList(0, Math.min(3, limit.size())));
            sb.append(",\"InitialLimitTunnelProtocols\":")
                    .append(jsonArray(initial));
        } else {
            sb.append(",\"InitialLimitTunnelProtocols\":[")
                    .append("\"FRONTED-MEEK-CDN-OSSH\",")
                    .append("\"FRONTED-MEEK-OSSH\",")
                    .append("\"UNFRONTED-MEEK-HTTPS-OSSH\"]");
        }
        sb.append(",\"InitialLimitTunnelProtocolsCandidateCount\":15");
        int w = normalizeWorkers(workers);
        if (w > 0) {
            sb.append(",\"ConnectionWorkerPoolSize\":").append(w);
        }
        return sb.append('}').toString();
    }
}
