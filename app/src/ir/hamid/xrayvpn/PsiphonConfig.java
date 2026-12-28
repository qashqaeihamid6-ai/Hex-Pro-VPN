package ir.hamid.xrayvpn;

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

    private PsiphonConfig() {
    }

    /** True for modes that run Psiphon inside/alongside the core. */
    public static boolean usesPsiphon(String mode) {
        return "psiphon".equals(mode) || "psiphon-warp".equals(mode)
                || "warp-psiphon".equals(mode);
    }

    /**
     * Overlay JSON for one mode. Fronted-meek first for the initial
     * candidates; chained modes (Psiphon inside/around MASQUE) carry
     * TCP only, and every protocol named here is TCP, matching the
     * core's chained list in psiphon.rs.
     */
    public static String overlayJson(String mode) {
        return "{"
                + "\"ServerEntrySignaturePublicKey\":\""
                + SERVER_ENTRY_SIGNATURE_KEY + "\","
                + "\"InitialLimitTunnelProtocols\":["
                + "\"FRONTED-MEEK-CDN-OSSH\","
                + "\"FRONTED-MEEK-OSSH\","
                + "\"UNFRONTED-MEEK-HTTPS-OSSH\"],"
                + "\"InitialLimitTunnelProtocolsCandidateCount\":15"
                + "}";
    }
}
