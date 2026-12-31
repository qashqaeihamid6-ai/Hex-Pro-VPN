package ir.hamid.xrayvpn;

import java.util.ArrayList;
import java.util.List;

/**
 * Multi-stage connection plan for the Aether-backed modes.
 *
 * Why stages: on heavily filtered networks (Iran in particular) a single
 * attempt often fails for a transport-specific reason, not because WARP is
 * unreachable: UDP/QUIC gets cut after a few packets, or the TLS ClientHello
 * carrying a cloudflareclient.com SNI is reset. The Aether core already
 * ships the countermeasures (--fragment fragments that ClientHello, --h2
 * moves MASQUE onto TCP 443, --noize profiles reshape the WireGuard
 * handshake, thorough/ironclad scans sweep wider); v2.0 simply never turned
 * them on and gave registration+scan one fixed 120 s budget, so the scan
 * was killed before it could finish. Each stage below turns on one more
 * countermeasure and gets its own budget. Idea of staged fallback with a
 * live progress path follows the approach of UAC SNI Spoofer for Android
 * (https://github.com/Floxu1/UAC-SNI-Spoofer-Android, AGPL-3.0); no code
 * was taken from it.
 */
public final class ScanPlan {

    public static final class Stage {
        public final String labelFa;
        public final List<String> extraArgs;
        public final long timeoutMs;
        /** Core budgets for this stage (v4.6, verified flags in the
         *  bundled cli.rs: --startup-secs default 30,
         *  --validate-secs default 10). Peer stages dial one known
         *  gateway, so 10/6 is plenty; scan stages get 20/10. The
         *  old global 45/12 taxed every failed stage. */
        public int startupSecs = 20;
        public int validateSecs = 10;
        /** --peer target of a peer-first stage, "" for scan stages. */
        public String peer = "";
        /** Transport this stage dials: h2|h3|wg|"" (scan decides). */
        public String transport = "";
        /** Warm-cache SNI must not be overwritten by the SNI probe
         *  winner replacement in the service. */
        public boolean sniLocked = false;

        Stage(String labelFa, long timeoutMs, String... args) {
            this.labelFa = labelFa;
            this.timeoutMs = timeoutMs;
            this.extraArgs = new ArrayList<>();
            for (String a : args) extraArgs.add(a);
        }

        Stage peerStage(String peer, String transport) {
            this.peer = peer == null ? "" : peer;
            this.transport = transport == null ? "" : transport;
            this.startupSecs = 10;
            this.validateSecs = 6;
            return this;
        }

        /** SNI this stage will send (single name only; a comma list
         *  means the core picks, so report ""). */
        public String sniArg() {
            int i = extraArgs.indexOf("--masque-sni");
            if (i < 0 || i + 1 >= extraArgs.size()) return "";
            String v = extraArgs.get(i + 1);
            return v.contains(",") ? "" : v;
        }
    }

    private ScanPlan() {
    }

    /**
     * v4.6: the standalone Aether (gool) engine selection is
     * removed — the Aether core still powers WARP MASQUE/WireGuard
     * internally, it is just no longer a user-facing engine. A
     * legacy stored/remembered "aether" (or "gool") maps safely
     * to "masque" instead of breaking the connect.
     */
    public static String normalizeEngine(String engine) {
        if (engine == null) return "";
        String e = engine.trim();
        return ("aether".equals(e) || "gool".equals(e)) ? "masque" : e;
    }

    /** Auto ladder: a no-WARP-key path first, so the user connects even
     *  when registration/endpoint scan is filtered on their network. */
    public static java.util.List<String> autoOrder(boolean hasXrayProfile) {
        return autoOrder(hasXrayProfile, "");
    }

    /**
     * Auto ladder with per-network memory (v2.6): the engine that last
     * connected on this network type (Wi-Fi vs mobile data) goes first.
     * Real-phone evidence 2026-12-27: on Wi-Fi every engine connects,
     * but on Irancell mobile data direct MASQUE scans find zero
     * candidates (DPI) while Psiphon paths connect — so on that network
     * auto should start with Psiphon instead of rescanning MASQUE for
     * minutes. The rest of the ladder stays as fallback, unchanged.
     */
    public static java.util.List<String> autoOrder(boolean hasXrayProfile,
                                                   String rememberedEngine) {
        return autoOrder(hasXrayProfile, rememberedEngine, "");
    }

    /**
     * Auto ladder by network type (v2.8). Evidence: on Irancell mobile
     * data direct MASQUE/WireGuard scans find zero candidates while
     * Psiphon-carrying paths connect (UAC PoW log 2026-12-28: MASQUE
     * H2 ready ~5.9 s, Psiphon connected ~3.1 s later, ~9.1 s total).
     * With no remembered engine, mobile data therefore starts with
     * Psiphon-over-WARP instead of burning a direct scan first. On
     * Wi-Fi/fixed, MASQUE H2 leads (LML-VPN order, idea only).
     * A remembered engine still goes first on either.
     */
    public static java.util.List<String> autoOrder(boolean hasXrayProfile,
                                                   String rememberedEngine,
                                                   String netKey) {
        java.util.List<String> order = new ArrayList<>();
        if ("mobile".equals(netKey)) {
            order.add("psiphon-warp");  // PoW: fastest proven on Irancell
            order.add("psiphon");       // no key, no endpoint scan needed
            order.add("warp-psiphon");  // register+scan out through Psiphon
            order.add("masque");
            order.add("warp");
        } else {
            order.add("masque");
            order.add("warp");      // v2.9.2: WG proven on Wi-Fi where MASQUE finds no gateway
            order.add("psiphon");
            order.add("warp-psiphon");
            order.add("psiphon-warp");
        }
        if (hasXrayProfile) order.add("xray");
        // No aether/gool in the ladder (v4.6); a legacy remembered
        // "aether" leads as masque instead.
        String remembered = normalizeEngine(rememberedEngine);
        if (!remembered.isEmpty() && order.remove(remembered)) {
            order.add(0, remembered);
        }
        return order;
    }

    /**
     * First-pass cap for a user-chosen Psiphon country before falling
     * back to auto region (v2.8). UAC tries the remembered country
     * ~10 s then any; v2.6 waited 75/110 s. Auto mode caps hard
     * (15 s Psiphon-only, 30 s chained incl. the MASQUE leg); manual
     * keeps a longer window since the user picked that engine/country.
     */
    public static long regionFirstPassCapMs(String mode, boolean auto) {
        boolean chained = !"psiphon".equals(mode);
        if (auto) return chained ? 30000 : 15000;
        return chained ? 75000 : 45000;
    }

    /** A remembered gateway we may dial directly with --peer:
     *  IPv4:port or [IPv6]:port, nothing else. */
    public static boolean isValidPeer(String peer) {
        if (peer == null) return false;
        String p = peer.trim();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "^(?:\\d{1,3}(?:\\.\\d{1,3}){3}|\\[[0-9a-fA-F:]+\\]):(\\d{2,5})$")
                .matcher(p);
        if (!m.matches()) return false;
        int port = Integer.parseInt(m.group(1));
        return port > 0 && port <= 65535;
    }

    /**
     * Short first stage dialling the remembered clean gateway
     * directly (--peer skips scanning entirely in the core), or null
     * when the mode/peer does not apply. UAC reuses its saved clean
     * IPv6 gateway and reconnects in ~5.7 s; the core's own
     * quick-reconnect ring can otherwise verify up to 8 cached
     * gateways sequentially at 5 s each before scanning.
     */
    public static Stage peerStage(String mode, String peer) {
        if (!isValidPeer(peer)) return null;
        String p = peer.trim();
        switch (mode) {
            case "masque":
                // v4.6 short cap: a live gateway verifies in ~1 s;
                // 15 s only ever paid for a dead one.
                return new Stage(I18n.t("اتصال مستقیم به endpoint ذخیره‌شده"),
                        8000, "--scan", "turbo", "--quick-reconnect",
                        "--h2", "--dual", "--noize", "firewall",
                        "--masque-sni", SniProbe.sniListArg(),
                        "--peer", p).peerStage(p, "h2");
            case "psiphon-warp":
                // Psiphon leg adds ~3 s after MASQUE is up (field
                // log), so the chain keeps a longer cap.
                return new Stage(I18n.t("سایفون روی وارپ — endpoint ذخیره‌شده"),
                        15000, "--scan", "turbo", "--quick-reconnect",
                        "--h2", "--dual", "--noize", "firewall",
                        "--masque-sni", SniProbe.sniListArg(),
                        "--peer", p).peerStage(p, "h2");
            case "warp":
                return new Stage(I18n.t("اتصال مستقیم به endpoint ذخیره‌شده"),
                        8000, "--scan", "turbo", "--quick-reconnect",
                        "--dual", "--peer", p).peerStage(p, "wg");
            default:
                return null;
        }
    }

    /** Warm-cache stage: exact peer+transport+SNI that last carried
     *  verified traffic on this network (v4.6). Shortest cap; if it
     *  is stale the peer-first list follows immediately. */
    public static Stage warmStage(String mode, WarpFast.Warm warm) {
        if (warm == null || !isValidPeer(warm.peer)) return null;
        String p = warm.peer.trim();
        String transport = warm.transport.isEmpty()
                ? ("warp".equals(mode) ? "wg" : "h2") : warm.transport;
        List<String> args = new ArrayList<>();
        args.add("--scan"); args.add("turbo");
        args.add("--no-quick-reconnect");
        if ("wg".equals(transport) || "warp".equals(mode)) {
            args.add("--dual");
        } else {
            args.add("h3".equals(transport) ? "--h3" : "--h2");
            args.add("--dual");
            args.add("--noize"); args.add("firewall");
            args.add("--masque-sni");
            args.add(warm.sni.isEmpty() ? SniProbe.sniListArg() : warm.sni);
        }
        args.add("--peer"); args.add(p);
        long cap = "psiphon-warp".equals(mode) ? 15000 : 6000;
        Stage st = new Stage(I18n.t("اتصال سریع با endpoint تأییدشده‌ی اخیر"),
                cap, args.toArray(new String[0]))
                .peerStage(p, "warp".equals(mode) ? "wg" : transport);
        st.sniLocked = !warm.sni.isEmpty();
        return st;
    }

    /**
     * Peer-first short list (v4.6): dial known gateways directly
     * with --peer BEFORE any scan stage, so a cold connect no
     * longer pays the core's 297-gateway MASQUE scan when a fixed
     * gateway answers. Order: registration-assigned endpoint,
     * then WarpFast.FIXED_PEERS (deduped against warm/remembered,
     * which are staged earlier). Primary transport (per-network
     * history, WarpFast.transportOrder) tries the first peers,
     * the other transport retries the head of the list (H2 retry
     * with --fragment), then port fallbacks/IPv6. Short caps: a
     * dead peer costs seconds, not a scan budget. Auto mode gets
     * a shorter list so the 120 s ladder budget survives for the
     * Psiphon engines; manual gets the full list. Scan stages
     * still follow unchanged as fallback.
     */
    public static List<Stage> peerFirstStages(String mode, String assignedPeer,
                                              List<String> exclude,
                                              List<String> transports,
                                              boolean autoChain) {
        List<Stage> out = new ArrayList<>();
        if (!"masque".equals(mode) && !"psiphon-warp".equals(mode)
                && !"warp".equals(mode)) {
            return out;
        }
        List<String> peers = WarpFast.peerCandidates(assignedPeer, exclude);
        if ("warp".equals(mode)) {
            // WireGuard to a MASQUE gateway is a guess; try only
            // the head of the list, then let the WG scan work.
            int n = Math.min(autoChain ? 2 : 3, peers.size());
            for (int i = 0; i < n; i++) {
                String p = peers.get(i);
                out.add(new Stage(I18n.t("اتصال مستقیم به endpoint شناخته‌شده"),
                        7000, "--scan", "turbo", "--no-quick-reconnect",
                        "--dual", "--peer", p).peerStage(p, "wg"));
            }
            return out;
        }
        String primary = transports != null && !transports.isEmpty()
                ? transports.get(0) : "h2";
        String secondary = "h2".equals(primary) ? "h3" : "h2";
        long cap = "psiphon-warp".equals(mode) ? 15000 : 7000;
        // Bounded totals: worst case ~28 s of peer dials in auto
        // (inside the 120 s ladder), ~63 s manual masque, ~90 s
        // manual psiphon-warp (chain cap is longer) before scan.
        boolean chained = "psiphon-warp".equals(mode);
        int primaryCount = Math.min(autoChain ? 3 : 4, peers.size());
        int secondaryCount = Math.min(autoChain || chained ? 1 : 2,
                peers.size());
        for (int i = 0; i < primaryCount; i++) {
            out.add(peerDialStage(mode, peers.get(i), primary, cap, false));
        }
        for (int i = 0; i < secondaryCount; i++) {
            out.add(peerDialStage(mode, peers.get(i), secondary, cap, true));
        }
        if (!autoChain) {
            int rest = Math.min(peers.size(), primaryCount + (chained ? 1 : 3));
            for (int i = primaryCount; i < rest; i++) {
                out.add(peerDialStage(mode, peers.get(i), primary, cap, false));
            }
        }
        return out;
    }

    private static Stage peerDialStage(String mode, String peer,
                                       String transport, long capMs,
                                       boolean fragmentRetry) {
        List<String> args = new ArrayList<>();
        args.add("--scan"); args.add("turbo");
        args.add("--no-quick-reconnect");
        if (fragmentRetry && "h2".equals(transport)) args.add("--fragment");
        args.add("h3".equals(transport) ? "--h3" : "--h2");
        args.add("--dual");
        args.add("--noize"); args.add("firewall");
        args.add("--masque-sni"); args.add(SniProbe.sniListArg());
        args.add("--peer"); args.add(peer);
        String label = "psiphon-warp".equals(mode)
                ? I18n.t("سایفون روی وارپ — endpoint شناخته‌شده")
                : I18n.t("اتصال مستقیم به endpoint شناخته‌شده");
        return new Stage(label, capMs, args.toArray(new String[0]))
                .peerStage(peer, transport);
    }

    /**
     * Known-good MASQUE gateways from field intel 2026-12-28 (MCI /
     * Hamrah-e Aval): H3 opener STUN answered on 162.159.198.2 and
     * 162.159.199.1 and IPv6 2606:4700:103::1/::2; ports in use
     * 8095/1701/4500/4443/8443/500/443. Dialled directly (--peer,
     * H2/TCP 443) on mobile data when no remembered endpoint exists,
     * short caps so a dead one costs seconds. Per-network method
     * ranking idea: MLM VPN (ideas only, see licenses).
     */
    public static java.util.List<Stage> knownGoodPeerStages(String mode) {
        java.util.List<Stage> out = new ArrayList<>();
        if (!"masque".equals(mode) && !"psiphon-warp".equals(mode)) return out;
        String[] peers = {"162.159.198.2:443", "[2606:4700:103::1]:443",
                "162.159.199.1:443"};
        for (String peer : peers) {
            out.add(new Stage(I18n.t("اتصال مستقیم به endpoint شناخته‌شده"),
                    "psiphon-warp".equals(mode) ? 15000 : 7000,
                    "--scan", "turbo", "--no-quick-reconnect",
                    "--h2", "--dual", "--noize", "firewall",
                    "--masque-sni", SniProbe.sniListArg(),
                    "--peer", peer).peerStage(peer, "h2"));
        }
        return out;
    }

    /** Persian label for a network-type key (wifi|mobile|fixed|other). */
    public static String networkLabelFa(String netKey) {
        switch (netKey == null ? "" : netKey) {
            case "wifi": return I18n.t("وای‌فای");
            case "mobile": return I18n.t("داده‌ی موبایل");
            case "fixed": return I18n.t("شبکه‌ی ثابت");
            default: return I18n.t("این شبکه");
        }
    }

    /** Diagnostics report header with the real, dynamic app version. */
    public static String diagnosticsHeader(String versionName) {
        String v = versionName == null ? "" : versionName.trim();
        return I18n.t("گزارش تشخیص خودکار Hex Pro VPN") + (v.isEmpty() ? "" : " " + v);
    }

    /**
     * True when a core log line says a full endpoint scan finished with
     * ZERO usable candidates. The core then loops "rescanning shortly"
     * with the same scan forever, so the app must end the stage itself
     * and move to the next stage/engine instead of waiting out the
     * stage budget (v2.5 auto burned ~5 minutes this way on Irancell).
     */
    public static boolean isZeroCandidateScan(String line) {
        if (line == null) return false;
        String l = line.toLowerCase();
        return l.contains("scan deadline reached with no")
                || l.contains("no clean endpoint")
                || (l.contains("no usable") && l.contains("rescanning"));
    }

    /**
     * The core's own scan deadline per mode/scan (Aether v2.5.0
     * prober.rs / wg_prober.rs strategy tables; there is no CLI flag
     * to change it). App stage budgets must exceed this plus tunnel
     * validation time, or a scan that would have selected a candidate
     * at its deadline is killed first. Note thorough has
     * target_successes=0 in the core: it never exits early, it always
     * runs the full deadline (WG 250 s, MASQUE 300 s).
     */
    public static long scanDeadlineMs(String mode, String scan) {
        boolean wg = "warp".equals(mode);
        switch (scan == null ? "" : scan) {
            case "turbo": return wg ? 30000 : 45000;
            case "thorough": return wg ? 250000 : 300000;
            case "verified": return 60000;
            case "ironclad": return 180000;
            default: return wg ? 80000 : 120000; // balanced
        }
    }

    /** Stage budget: core scan deadline + validation margin. */
    private static long budget(String mode, String scan, long marginMs) {
        return scanDeadlineMs(mode, scan) + marginMs;
    }

    /** Cap a user scan choice for a stage that must select quickly:
     *  thorough/ironclad never exit early in the core. */
    private static String quickScan(String userScan, String replacement) {
        return ("thorough".equals(userScan) || "ironclad".equals(userScan))
                ? replacement : userScan;
    }

    /**
     * A generated-config rejection (e.g. Xray refusing the shared SOCKS
     * chain config) will fail identically for every chained engine, so the
     * auto ladder must stop instead of burning minutes per engine.
     */
    public static boolean isFatalConfigError(String message) {
        if (message == null) return false;
        String m = message.toLowerCase();
        return m.contains("config error") || m.contains("failed to parse json config")
                || m.contains("failed to build outbound") || m.contains("failed to build inbound")
                || m.contains("has been removed and migrated");
    }

    /**
     * Psiphon exit-country choices {code, Persian label}; "" = auto.
     * Codes are ISO 3166-1 alpha-2, passed as --psiphon-region; the
     * Aether core uppercases and validates them (2 letters) and sets
     * Psiphon's EgressRegion. All of these are in the egress list the
     * core logged on the contact's phone (AT AU BE CA CH CZ DE DK ES
     * FR GB IE IN IT JP LT NL NO PL RO RS SE SG US). US/CA/FR/SE/CH
     * have fewer Psiphon servers, so a chosen region can take long or
     * fail while auto connects — the service falls back to auto once
     * (v2.6) instead of hanging on the region.
     */
    public static String[][] psiphonRegions() {
        // v4.9: the full egress list the core logged on the
        // contact's phone (see above), not just the original
        // eight. Order: auto, then the proven/common exits, then
        // the rest alphabetically by code. A region with few
        // servers still gets the bounded first pass + auto
        // fallback, so picking a rare country cannot hang.
        return new String[][]{
                {"", "خودکار (بهترین کشور موجود)"},
                {"DE", "آلمان"}, {"NL", "هلند"}, {"GB", "بریتانیا"},
                {"FR", "فرانسه"}, {"US", "آمریکا"}, {"CA", "کانادا"},
                {"SE", "سوئد"}, {"CH", "سوئیس"},
                {"AT", "اتریش"}, {"AU", "استرالیا"}, {"BE", "بلژیک"},
                {"CZ", "چک"}, {"DK", "دانمارک"}, {"ES", "اسپانیا"},
                {"IE", "ایرلند"}, {"IN", "هند"}, {"IT", "ایتالیا"},
                {"JP", "ژاپن"}, {"LT", "لیتوانی"}, {"NO", "نروژ"},
                {"PL", "لهستان"}, {"RO", "رومانی"}, {"RS", "صربستان"},
                {"SG", "سنگاپور"},
        };
    }

    /** True when a stored region code is in the offered list. */
    public static boolean isKnownRegion(String code) {
        if (code == null || code.isEmpty()) return true; // auto
        for (String[] r : psiphonRegions()) {
            if (r[0].equals(code)) return true;
        }
        return false;
    }

    /**
     * v4.9 battery: exit-watchdog sleep between probes. Success
     * keeps the proven 30 s cadence; consecutive failures back
     * off 10 s -> 20 s -> 40 s -> 60 s cap instead of probing a
     * dead tunnel every 10 s forever (each probe is a TLS
     * handshake through the tunnel). Recovery is still detected
     * within a minute, and the UI already shows unverified.
     */
    public static long watchdogSleepMs(int failures) {
        if (failures <= 0) return 60000; // v5.1 battery: healthy exit re-check 60s
        if (failures == 1) return 10000;
        if (failures == 2) return 20000;
        if (failures == 3) return 40000;
        return 60000;
    }

    /**
     * v4.9 battery: UI ticker cadence. Connecting needs 500 ms
     * (stage timer/progress), a verified tunnel only changes its
     * clock once a second (1000 ms), the log tab 1000 ms, and
     * idle home 3000 ms (nothing on it changes faster).
     */
    public static long tickerDelayMs(boolean connecting, boolean running,
                                     boolean logTab) {
        if (connecting) return 500; // connect UX unchanged
        if (running || logTab) return 2000; // v5.1 battery
        return 5000;
    }

    /** Persian label for a Psiphon region code ("" = auto). */
    public static String regionLabelFa(String code) {
        for (String[] r : psiphonRegions()) {
            if (r[0].equals(code == null ? "" : code)) return r[1];
        }
        return code == null ? "" : code;
    }

    /** Modes whose traffic exits through Psiphon (region applies). */
    public static boolean usesPsiphonRegion(String mode) {
        return "psiphon".equals(mode) || "psiphon-warp".equals(mode)
                || "warp-psiphon".equals(mode);
    }

    /** Modes that need a registered WARP identity before connecting. */
    public static boolean needsIdentity(String mode) {
        return !"psiphon".equals(mode) && !"xray".equals(mode) && !"firefox".equals(mode);
    }

    /** Which identity --register should provision before scanning. */
    public static String registerTarget(String mode) {
        switch (normalizeEngine(mode)) {
            case "warp": return "wg";
            case "psiphon": return "";
            default: return "masque";
        }
    }

    /** Identity file the core writes for a mode, beside the base config. */
    public static String identityFile(String mode) {
        switch (mode) {
            // Core identity_path(): WireGuard identity is the base file
            // itself; MASQUE is <base>-masque, gool <base>-masque-gool.
            // (v2.2 looked for aether-wg.toml, which never exists, so the
            // WireGuard identity check re-registered on every connect.)
            case "warp": return "aether.toml";
            // Legacy gool identity name kept harmless if ever
            // asked; no engine selects it since v4.6.
            case "aether": return "aether-masque-gool.toml";
            default: return "aether-masque.toml";
        }
    }

    /**
     * Stages for one mode. A manually chosen engine gets the full
     * ladder (thorough/ironclad stay available there and via an
     * explicit full-scan choice). In auto mode (v2.6) each direct-scan
     * engine gets ONE short stage: on a zero-candidate network (e.g.
     * Irancell DPI) auto must fall through to the Psiphon paths in
     * well under a minute instead of rescanning MASQUE QUIC/ironclad
     * for ~5 minutes, and a zero-candidate scan ends the stage at
     * once (isZeroCandidateScan). Stage budgets exceed the core's own
     * scan deadline + validation margin (scanDeadlineMs); several
     * v2.5 budgets were shorter than the core deadline, so thorough
     * stages could never select a candidate before being killed.
     */
    public static List<Stage> stages(String mode, String scan, boolean rescan,
                                     boolean autoChain) {
        mode = normalizeEngine(mode); // legacy aether/gool -> masque
        String userScan = scan == null || scan.isEmpty() ? "balanced" : scan;
        List<Stage> all = new ArrayList<>();
        String quick = rescan ? "--no-quick-reconnect" : "--quick-reconnect";
        if (autoChain) {
            switch (mode) {
                case "psiphon":
                    // v3.0: fronted-meek-first overlay + Iran CDN sets;
                    // auto-shape first, CDN-only second, both capped so
                    // auto falls through instead of hanging 60 s once.
                    all.add(new Stage(I18n.t("اتصال سایفون (بدون کلید وارپ)"),
                            45000, "--psiphon-cdn-sets", PsiphonConfig.CDN_SETS));
                    all.add(new Stage(I18n.t("سایفون از مسیر CDN (meek)"),
                            45000, "--psiphon-mode", "cdn",
                            "--psiphon-cdn-sets", PsiphonConfig.CDN_SETS));
                    break;
                case "warp-psiphon":
                    // Psiphon must connect first, then the MASQUE scan
                    // rides through it. No fragment: the H2 leg runs
                    // inside Psiphon, nothing to fragment against.
                    all.add(new Stage(I18n.t("وارپ روی سایفون — ثبت و اسکن از مسیر سایفون"),
                            150000, "--scan", "turbo", quick, "--h2", "--dual",
                            "--psiphon-cdn-sets", PsiphonConfig.CDN_SETS));
                    break;
                case "psiphon-warp":
                    // Fast path first (v2.8, UAC PoW evidence): plain
                    // MASQUE H2, dual-stack (UAC won on IPv6), turbo
                    // early-stop scan, core-default firewall noize, NO
                    // fragmentation. Fragment+gfw stays as fallback.
                    all.add(new Stage(I18n.t("سایفون روی وارپ — مسیر سریع HTTP/2 (IPv4+IPv6)"),
                            60000, "--scan", "turbo", quick, "--h2", "--dual",
                            "--noize", "firewall",
                            "--masque-sni", SniProbe.sniListArg(),
                            "--psiphon-cdn-sets", PsiphonConfig.CDN_SETS));
                    all.add(new Stage(I18n.t("سایفون روی وارپ — MASQUE HTTP/2 با فرگمنت"),
                            75000, "--scan", "turbo", "--no-quick-reconnect", "--fragment", "--h2",
                            "--dual", "--noize", "gfw"));
                    break;
                case "warp":
                    String ws = quickScan(userScan, "balanced");
                    all.add(new Stage(I18n.t("اتصال با endpoint ذخیره‌شده یا اسکن ") + scanFa(ws),
                            budget("warp", ws, 40000), "--scan", ws, quick, "--dual"));
                    break;
                default: // masque v3.1 SNI-first (arman idea): default
                    // SNI gets cut ~20s in on Irancell; alternate names
                    // tunnel in 2-9s. Comma list: core picks per gateway.
                    // Budgets must exceed the core's 45 s turbo scan
                    // deadline (scanDeadlineMs) plus validation time:
                    // the old 30/30/45 s caps killed stages before a
                    // candidate selected at the deadline could verify.
                    // Zero-candidate scans still end a stage at once.
                    all.add(new Stage(I18n.t("MASQUE با SNI جایگزین (مسیر سریع)"),
                            60000, "--scan", "turbo", quick,
                            "--h2", "--dual", "--noize", "firewall",
                            "--masque-sni", SniProbe.sniListArg()));
                    all.add(new Stage(I18n.t("MASQUE مسیر سریع HTTP/2 (IPv4+IPv6) با اسکن سریع"),
                            60000, "--scan", "turbo", "--no-quick-reconnect",
                            "--h2", "--dual", "--noize", "firewall"));
                    all.add(new Stage(I18n.t("MASQUE روی HTTP/2 با فرگمنت و اسکن سریع"),
                            75000, "--scan", "turbo", "--no-quick-reconnect",
                            "--fragment", "--fragment-size", "100-200",
                            "--fragment-delay", "1-3",
                            "--h2", "--dual", "--noize", "gfw"));
                    break;
            }
            return all;
        }
        switch (mode) {
            case "warp": {
                // WG thorough in the core has target_successes=0 and a
                // 250 s deadline: it finds candidates but never selects
                // one early. Lead with a scan that selects (verified:
                // target 6, 60 s), keep thorough as the wide fallback
                // with a budget that actually lets it finish.
                String first = quickScan(userScan, "verified");
                all.add(new Stage(I18n.t("اتصال با endpoint ذخیره‌شده یا اسکن ") + scanFa(first),
                        budget("warp", first, 40000), "--scan", first, quick, "--fragment"));
                all.add(new Stage(I18n.t("اسکن کامل با پوشش WireGuard قوی‌تر (gfw)"),
                        budget("warp", "thorough", 40000), "--scan", "thorough",
                        "--no-quick-reconnect", "--fragment", "--noize", "gfw"));
                all.add(new Stage(I18n.t("اسکن تأییدی ironclad با پوشش حداکثری"),
                        budget("warp", "ironclad", 40000), "--scan", "ironclad",
                        "--no-quick-reconnect", "--fragment", "--noize", "aggressive"));
                break;
            }
            case "psiphon":
                // Psiphon alone: no WARP key, no endpoint scan. Stage 2
                // restricts to CDN-fronted meek for networks blocking rest.
                all.add(new Stage(I18n.t("اتصال سایفون (بدون کلید وارپ)"),
                        90000, "--psiphon-cdn-sets", PsiphonConfig.CDN_SETS));
                all.add(new Stage(I18n.t("سایفون از مسیر CDN (meek)"), 120000,
                        "--psiphon-mode", "cdn",
                        "--psiphon-cdn-sets", PsiphonConfig.CDN_SETS));
                break;
            case "psiphon-warp": {
                // Psiphon over WARP (PoW, like UAC): MASQUE HTTP/2 base,
                // Psiphon carried inside it.
                String first = quickScan(userScan, "balanced");
                all.add(new Stage(I18n.t("سایفون روی وارپ — مسیر سریع HTTP/2 (IPv4+IPv6)"),
                        60000, "--scan", "turbo", quick, "--h2", "--dual",
                        "--noize", "firewall",
                        "--masque-sni", SniProbe.sniListArg(),
                        "--psiphon-cdn-sets", PsiphonConfig.CDN_SETS));
                all.add(new Stage(I18n.t("سایفون روی وارپ — MASQUE HTTP/2 با فرگمنت"),
                        budget("psiphon-warp", first, 60000), "--scan", first, "--no-quick-reconnect",
                        "--fragment", "--h2", "--dual", "--noize", "gfw"));
                all.add(new Stage(I18n.t("سایفون روی وارپ — اسکن کامل ironclad"),
                        budget("psiphon-warp", "ironclad", 60000), "--scan", "ironclad",
                        "--no-quick-reconnect", "--fragment", "--h2",
                        "--noize", "aggressive"));
                break;
            }
            case "warp-psiphon": {
                // WARP over Psiphon (reverse): registration and the MASQUE
                // HTTP/2 dial go out through Psiphon, so a filtered
                // registration API / endpoint scan is bypassed.
                String first = quickScan(userScan, "balanced");
                all.add(new Stage(I18n.t("وارپ روی سایفون — ثبت و اسکن از مسیر سایفون"),
                        budget("warp-psiphon", first, 90000), "--scan", first, quick,
                        "--fragment", "--h2"));
                all.add(new Stage(I18n.t("وارپ روی سایفون — اسکن کامل از مسیر سایفون"),
                        budget("warp-psiphon", "thorough", 60000), "--scan", "thorough",
                        "--no-quick-reconnect", "--fragment", "--h2", "--noize", "gfw"));
                break;
            }
            default: { // masque
                // LML-VPN order: MASQUE over HTTP/2 (TCP 443) first — on
                // filtered networks UDP/QUIC is cut first — with turbo
                // scan + gfw noize; then HTTP/3; then a wide ironclad
                // sweep over both IP families.
                String second = quickScan(userScan, "balanced");
                all.add(new Stage(I18n.t("MASQUE با SNI جایگزین (مسیر سریع)"),
                        60000, "--scan", "turbo", quick,
                        "--h2", "--dual", "--noize", "firewall",
                        "--masque-sni", SniProbe.sniListArg()));
                all.add(new Stage(I18n.t("MASQUE مسیر سریع HTTP/2 (IPv4+IPv6) با اسکن سریع"),
                        60000, "--scan", "turbo", "--no-quick-reconnect",
                        "--h2", "--dual", "--noize", "firewall"));
                all.add(new Stage(I18n.t("MASQUE روی HTTP/2 (TCP 443) با فرگمنت و اسکن سریع"),
                        90000, "--scan", "turbo", "--no-quick-reconnect",
                        "--fragment", "--fragment-size", "100-200",
                        "--fragment-delay", "1-3",
                        "--h2", "--dual", "--noize", "gfw"));
                all.add(new Stage(I18n.t("MASQUE روی HTTP/3 (QUIC) با اسکن ") + scanFa(second),
                        budget("masque", second, 40000), "--scan", second,
                        "--no-quick-reconnect", "--fragment", "--noize", "gfw"));
                all.add(new Stage(I18n.t("MASQUE HTTP/2 با اسکن تأییدی ironclad (IPv4+IPv6)"),
                        budget("masque", "ironclad", 60000), "--scan", "ironclad",
                        "--no-quick-reconnect", "--fragment", "--h2",
                        "--noize", "aggressive", "--dual"));
                break;
            }
        }
        return all;
    }

    public static String scanFa(String scan) {
        switch (scan == null ? "" : scan) {
            case "turbo": return I18n.t("سریع");
            case "thorough": return I18n.t("کامل");
            case "verified": return I18n.t("تأییدشده");
            case "ironclad": return "ironclad";
            default: return I18n.t("متعادل");
        }
    }

    /** Turn a raw core log line into a short Persian progress label, or null. */
    public static String progressFa(String line) {
        if (line == null) return null;
        String l = line.toLowerCase();
        if (l.contains("psiphon")) {
            if (l.contains("tunnel") && (l.contains("established")
                    || l.contains("ready") || l.contains("connected"))) {
                return I18n.t("تونل سایفون برقرار شد؛ بررسی خروجی…");
            }
            return I18n.t("در حال اتصال سایفون…");
        }
        if (l.contains("register") || l.contains("provision") || l.contains("enroll")
                || l.contains("identity")) {
            return I18n.t("ساخت کلید و ثبت دستگاه WARP…");
        }
        if (l.contains("verifying cached gateway") || l.contains("retrying last known-good")
                || l.contains("cached gateway")) {
            return I18n.t("بررسی endpoint ذخیره‌شده‌ی قبلی…");
        }
        if (l.contains("no usable warp endpoint") || l.contains("rescanning")) {
            return I18n.t("endpoint قبلی جواب نداد؛ اسکن دوباره…");
        }
        if (l.contains("scanning") || l.contains("hunting") || l.contains("scan")) {
            return I18n.t("اسکن endpointهای WARP و انتخاب کمترین پینگ…");
        }
        if (l.contains("using cloudflare edge") || l.contains("establishing")
                || l.contains("ready") || l.contains("established")) {
            return I18n.t("تونل در حال برقراری است؛ بررسی خروجی…");
        }
        if (l.contains("reconnect")) {
            return I18n.t("اتصال دوباره به تونل…");
        }
        return null;
    }

    /**
     * Classify a failure from the core's last log lines into a precise,
     * actionable Persian message.
     */
    public static String explainFailure(String modeLabel, String logTail) {
        String l = logTail == null ? "" : logTail.toLowerCase();
        if (l.contains("exec format") || l.contains("cannot execute")
                || l.contains("permission denied") || l.contains("libaether")
                || l.contains("core exited") || l.contains("هسته متوقف")) {
            return I18n.t("هسته‌ی اتصال روی این گوشی همان اول اجرا نشد یا متوقف شد. ")
                    + I18n.t("اپ را یک بار حذف و دوباره نصب کن؛ اگر باز هم شد، از تب «لاگ» ")
                    + I18n.t("«تشخیص خودکار» را بزن و گزارشش را بفرست.");
        }
        if (l.contains("address already in use") || l.contains("bind")) {
            return I18n.t("پورت محلی هسته درگیر بود؛ نسخه‌ی جدید پورت آزاد انتخاب می‌کند. ")
                    + I18n.t("اپ‌های VPN دیگر را ببند و دوباره تلاش کن.");
        }
        // No bare "psiphon" catch-all here: this is the failure path,
        // so progress text ("connecting…") must never be returned as
        // the error. Psiphon failures fall through to the specific
        // guidance below (missing binary / network / region).
        if (l.contains("register") || l.contains("provision") || l.contains("enroll")
                || l.contains("api.cloudflare") || l.contains("cloudflareclient")) {
            return I18n.t("ساخت کلید و ثبت دستگاه WARP کامل نشد؛ مسیر رسیدن به سرور ثبت ")
                    + I18n.t("کلادفلر روی این شبکه بسته یا کند است. اینترنت را عوض کن ")
                    + I18n.t("(وای‌فای/داده) و دوباره تلاش کن؛ موتور «سایفون» به کلید وارپ ")
                    + I18n.t("نیاز ندارد و موتور «وارپ روی سایفون» ثبت را از مسیر سایفون ")
                    + I18n.t("انجام می‌دهد.");
        }
        if (l.contains("no usable warp endpoint") || l.contains("no endpoint")
                || l.contains("scan")) {
            return I18n.t("هیچ endpoint سالمی برای ") + modeLabel + I18n.t(" روی این شبکه پیدا نشد؛ ")
                    + I18n.t("احتمالاً UDP و مسیرهای WARP روی این اپراتور بسته‌اند. ")
                    + I18n.t("حالت اسکن «کامل» و موتور MASQUE (که روی TCP هم تلاش می‌کند) ")
                    + I18n.t("را امتحان کن یا شبکه را عوض کن.");
        }
        if (l.contains("psiphon") && (l.contains("not found")
                || l.contains("no such") || l.contains("needs the"))) {
            return I18n.t("باینری سایفون داخل اپ پیدا نشد. اپ را یک بار حذف و دوباره ")
                    + I18n.t("نصب کن تا فایل‌های هسته سالم استخراج شوند.");
        }
        if (l.contains("psiphon")) {
            return I18n.t("اتصال سایفون روی این شبکه برقرار نشد. شبکه را عوض کن ")
                    + I18n.t("(وای‌فای/داده) یا کشور خروجی سایفون را روی «خودکار» بگذار ")
                    + I18n.t("و دوباره تلاش کن؛ لاگ عیب‌یابی را هم می‌توانی بفرستی.");
        }
        if (l.contains("permission") || l.contains("exec") || l.contains("no such file")) {
            return I18n.t("هسته‌ی اتصال روی این گوشی اجرا نشد. اپ را یک بار حذف و دوباره ")
                    + I18n.t("نصب کن تا فایل‌های هسته سالم استخراج شوند.");
        }
        return I18n.t("اتصال ") + modeLabel + I18n.t(" برقرار نشد. اسکن مجدد را بزن؛ اگر روی این ")
                + I18n.t("شبکه باز هم نشد، موتور دیگری یا شبکه‌ی دیگری را امتحان کن.");
    }

    /**
     * Mask anything credential-shaped before a log line is shown/shared:
     * Authorization/Cookie headers (whole value), Bearer/Basic/Hawk
     * schemes, private keys, tokens, passwords, URL userinfo, UUIDs
     * and long base64 blobs. IPs, endpoints, stage names and error
     * text stay readable for diagnosis.
     */
    public static String maskLog(String line) {
        if (line == null) return "";
        String out = line;
        // Authorization / Proxy-Authorization / Cookie: mask the
        // WHOLE value to end of line (v4.5, review P0-1). A Hawk
        // header carries id/ts/nonce/mac fields and a Basic/Bearer
        // value must not survive just because it is short or has
        // spaces after the scheme.
        out = out.replaceAll("(?i)\\b((?:proxy-)?authorization|cookie|set-cookie)"
                + "(\\s*[:=]\\s*).+", "$1$2***");
        // Auth schemes anywhere in the line, not only after a header
        // name: "Bearer <token>", "Basic <base64>", and Hawk with
        // its full field list to end of line.
        out = out.replaceAll("(?i)\\b(Hawk)\\s+.+", "$1 ***");
        out = out.replaceAll("(?i)\\b(Bearer|Basic)\\s+\\S+", "$1 ***");
        // JSON-style "token": "value" (quoted key and value).
        out = out.replaceAll("(?i)(\"(?:access[_-]?token|refresh[_-]?token|token|"
                + "password|secret|api[_-]?key|client[_-]?secret|private[_-]?key|"
                + "session|authorization)\"\\s*:\\s*\")[^\"]*(\")", "$1***$2");
        // key=value / key: value, quoted or bare.
        out = out.replaceAll("(?i)\\b(private[_-]?key|client[_-]?secret|secret|"
                + "access[_-]?token|refresh[_-]?token|token|password|passwd|"
                + "api[_-]?key|x-api-key|session)"
                + "(\\s*[:=]\\s*)(\"[^\"]*\"|\\S+)", "$1$2***");
        // URL userinfo credentials: scheme://user:pass@host
        out = out.replaceAll("(?i)([a-z][a-z0-9+.-]*://)[^/@\\s]+@", "$1***@");
        out = out.replaceAll("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-"
                + "[0-9a-fA-F]{4}-[0-9a-fA-F]{12}", "***-uuid-***");
        out = out.replaceAll("[A-Za-z0-9+/=_-]{40,}", "***");
        return out;
    }
}
