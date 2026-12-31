package ir.hamid.xrayvpn;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.TrafficStats;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import libv2ray.CoreCallbackHandler;
import libv2ray.CoreController;
import libv2ray.Libv2ray;

/**
 * One VPN service, several real engines:
 *  - xray:   user profile (vless/vmess/trojan/ss) straight into the TUN.
 *  - warp:   Aether core, WARP over WireGuard, auto-registered + endpoint scan.
 *  - masque: Aether core, WARP over MASQUE (HTTP/3, HTTP/2 fallback inside core).
 *  - auto:   masque -> warp -> psiphon paths -> xray profile,
 *            first that really works. (v4.6: no standalone
 *            Aether/gool engine; the Aether core powers WARP
 *            MASQUE/WireGuard internally. Legacy stored "aether"
 *            maps to masque via ScanPlan.normalizeEngine.)
 * For the Aether modes the core exposes a local SOCKS5 proxy and Xray's TUN
 * inbound forwards everything into it, so the whole device is covered.
 * This app is excluded from the TUN so the cores' own sockets do not loop.
 */
public class VpnEngineService extends VpnService implements CoreCallbackHandler {

    public static final String ACTION_START = "ir.hamid.xrayvpn.START";
    public static final String ACTION_STOP = "ir.hamid.xrayvpn.STOP";
    /** Kept for source compatibility only: v4.5 removed the state
     *  broadcasts (no receiver was ever registered; the UI polls
     *  the static fields), so nothing sends this any more. */
    public static final String ACTION_STATE = "ir.hamid.xrayvpn.STATE";
    public static final String EXTRA_ENGINE = "engine";       // auto|xray|warp|masque|psiphon|psiphon-warp|warp-psiphon|firefox (legacy aether -> masque)
    public static final String EXTRA_PROFILE_LINK = "link";   // for xray / auto fallback
    public static final String EXTRA_PROFILE_NAME = "name";
    public static final String EXTRA_SCAN = "scan";           // turbo|balanced|thorough
    public static final String EXTRA_RESCAN = "rescan";       // ignore cached gateway
    public static final String EXTRA_NEW_KEY = "newkey";      // wipe WARP identity first
    public static final String EXTRA_PSIPHON_REGION = "psiphon_region"; // "" = auto
    // v4.9: Psiphon protocol preference + Beast Mode workers
    // (shirokhorshid ideas only; see PsiphonConfig).
    public static final String EXTRA_PSIPHON_PROTOCOL = "psiphon_protocol";
    public static final String EXTRA_PSIPHON_WORKERS = "psiphon_workers";

    public static final int AETHER_SOCKS_PORT = 18191;
    public static final int PSIPHON_SOCKS_PORT = 18192;
    private static final String TAG = "HamidVPNPro";
    private static final int NOTIF_ID = 1002;
    private static final String CHANNEL_ID = "hamid_vpn_pro";
    private static final Pattern IP_PORT = Pattern.compile(
            "(\\d{1,3}(?:\\.\\d{1,3}){3}:\\d{2,5}|\\[[0-9a-fA-F:]+\\]:\\d{2,5})");

    // ---- shared state read by the UI ----
    public static volatile boolean running = false;
    public static volatile boolean connecting = false;
    // Lazy i18n: store the Persian SOURCE string, translated by
    // I18n.t() at the read site. Evaluating I18n.t() here ran at
    // class-load, before the saved language was applied, so the
    // initial status was stuck in Persian for English users.
    public static volatile String statusText = "قطع است";
    public static volatile String engineLabel = "—";
    public static volatile String engineKey = "";
    public static volatile String connectedName = "";
    public static volatile String endpoint = "";
    public static volatile String exitIp = "";
    public static volatile String exitLoc = "";
    public static volatile long pingMs = -1;
    public static volatile long connectedSince = 0;
    public static volatile String lastError = "";
    public static volatile String lastLogLine = "";
    public static volatile String firefoxQuota = "";
    public static volatile String firefoxLastError = "";
    // Strict exit verification (v3.3): running alone no longer means
    // "protected". exitVerified is true only after an independent
    // exit probe answered through the tunnel; an unverified tunnel
    // stays up in a checking/unverified state (statusText says so),
    // is NOT saved as last-ok, and must not be shown green.
    // MainActivity should render green only when
    // running && exitVerified, amber/checking when running &&
    // !exitVerified (exitChecking while the watchdog re-probes).
    public static volatile boolean exitVerified = false;
    public static volatile boolean exitChecking = false;
    public static volatile long lastVerifiedAt = 0;
    public static volatile long currentGeneration = 0;
    // Live scan progress for the UI (real values from the core log/stages).
    public static volatile String scanStageLabel = "";
    public static volatile int scanStageIndex = 0;
    public static volatile int scanStageTotal = 0;
    public static volatile long scanStartedAt = 0;
    public static volatile int endpointsSeen = 0;
    public static volatile String logTail = "";
    private static final java.util.ArrayDeque<String> logLines =
            new java.util.ArrayDeque<>();
    // Full timestamped, credential-masked log for the diagnostics page.
    private static final java.util.ArrayDeque<String> fullLogLines =
            new java.util.ArrayDeque<>();
    public static String fullLog() {
        synchronized (fullLogLines) {
            StringBuilder sb = new StringBuilder();
            for (String l : fullLogLines) sb.append(l).append('\n');
            return sb.toString();
        }
    }
    public static void logEvent(String msg) {
        String ts = new java.text.SimpleDateFormat("HH:mm:ss",
                java.util.Locale.US).format(new java.util.Date());
        synchronized (fullLogLines) {
            fullLogLines.addLast(ts + "  " + ScanPlan.maskLog(msg));
            while (fullLogLines.size() > 500) fullLogLines.removeFirst();
        }
    }
    private static volatile long baseTx = 0;
    private static volatile long baseRx = 0;

    // Core readiness markers from its own log (LML-VPN trusts the core's
    // end-to-end validated line when independent probes are blocked).
    private volatile boolean coreValidated = false;
    private volatile boolean innerValidated = false;
    private volatile boolean socksReady = false;
    // A full scan ended with zero usable candidates; the core would
    // rescan the same way forever, so the stage ends immediately.
    private volatile boolean zeroCandidateScan = false;
    private volatile int coreExitCode = Integer.MIN_VALUE;
    // v4.6 TTFE (time to first verified exit): connect start and
    // the winning stage's verified-exit time, logged per engine/
    // network so "faster" is measured, not asserted.
    private volatile long connectStartedAtMs = 0;
    private volatile long stageVerifiedAtMs = 0;
    // Serializes WARP registration so a background/parallel
    // registration can never race a second core writing the same
    // identity files.
    private final Object registerLock = new Object();

    private CoreController controller;
    private ParcelFileDescriptor tunInterface;
    private java.lang.Process aetherProcess;
    // WARP registration process (ensureIdentity), tracked so a user
    // cancel / generation change can kill it instead of leaving an
    // orphan registering (and writing identity) after stop.
    private volatile java.lang.Process registerProcess;
    private FirefoxProxy firefoxProxy;
    // Serializes Guardian pass refresh: concurrent proxy threads must
    // not mint/fetch passes in parallel or overwrite each other's.
    private final Object firefoxPassLock = new Object();
    // v5.2: true while a thread is minting/fetching a fresh
    // ProxyPass. Proxy workers that ask for a pass during the
    // refresh (including the worker carrying the refresh's own
    // Guardian request through our tunnel) get the current pass
    // immediately instead of blocking on firefoxPassLock, which
    // deadlocked the refresh until its HTTP read timeout.
    private volatile boolean firefoxPassRefreshing = false;
    private volatile Thread firefoxPassRefreshThread = null;
    private volatile FirefoxAuth.Pass firefoxPass;
    private volatile String firefoxAccessToken = "";
    private volatile String firefoxSessionToken = "";
    private Thread worker;
    private Thread watchdogThread;
    private volatile boolean stopRequested = false;
    // Connect/cancel race (v3.3): every start/stop claims a new
    // generation under stateLock; workers carry their generation and
    // stale results/errors/notifications are discarded. Start/stop
    // state transitions are serialized on stateLock (never held
    // across long network waits).
    private final Object stateLock = new Object();
    // Serializes the actual native core/TUN start/stop operations
    // (controller.startLoop/stopLoop, TUN establish/close, core
    // process destroy+wait) WITHOUT holding stateLock across them:
    // state transitions claim the fields under stateLock, release
    // it, then stop/start under this lock, so a slow native stop
    // no longer blocks start/stop/UI state reads — while a new
    // startLoop can still never race the previous stopLoop on the
    // same loopback ports. Lock order: never acquire stateLock
    // while holding lifecycleLock except briefly to install/check
    // fields in startTun, and never acquire lifecycleLock while
    // holding stateLock.
    private final Object lifecycleLock = new Object();
    private volatile long generation = 0;
    /** Global budget for one AUTO ladder run (all engines/stages
     *  together), v4.5. Manual single-engine connects keep their
     *  per-stage timeouts (a thorough scan may legitimately take
     *  longer); auto must fail over / give up in about two minutes
     *  instead of stacking every engine's full scan. */
    static final long AUTO_DEADLINE_MS = 120000;
    // Last successful-or-attempted start parameters, for the
    // network-change auto-reconnect. newKey/rescan are never
    // replayed (see scheduleNetworkReconnect).
    private volatile String lastEngine = "", lastLink = "", lastName = "";
    private volatile String lastScan = "balanced", lastPsiphonRegion = "";
    // v4.9 Psiphon preference for the current/last connect; set
    // from the START intent before the worker runs, replayed
    // as-is on network-change reconnect.
    private volatile String psiphonProtocol = "auto";
    private volatile int psiphonWorkers = 0;
    // Underlying (non-VPN) networks currently available, best-first
    // signature of the one the tunnel was built on. Guarded by
    // netLock; callbacks arrive on a binder thread.
    private final Object netLock = new Object();
    private final Map<Network, Integer> underlyingNets = new HashMap<>();
    private volatile String connectedNetSignature = "";
    private ConnectivityManager.NetworkCallback netCallback;
    private final Handler netHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingReconnect;
    private String pendingNetKey = "";
    private boolean pendingSave = false; // saveLastOk only once verified
    // v5.0: generation whose successful connection already kicked
    // the Xray subscription auto-update (once per connection).
    private volatile long subUpdateGen = -1;
    // v5.2: bounded retries when the auto-update could not start
    // (a manual refresh was running) or failed outright; before,
    // subUpdateGen was claimed up front and that connection never
    // auto-updated again. Watchdog markVerified re-triggers.
    private volatile long subUpdateTryGen = -1;
    private volatile int subUpdateTries = 0;
    static final int SUB_UPDATE_MAX_TRIES = 3;

    /**
     * v5.0 owner request: after EVERY successful connection, with
     * any engine/core, update the Xray subscription links in the
     * background (through this tunnel). "Successful" = exit
     * verified; called from the connect-success path and from
     * markVerified (watchdog promotion), once per generation.
     * Never blocks the connect flow.
     */
    private void maybeAutoUpdateSubs(long gen) {
        if (gen == subUpdateGen) return;
        synchronized (stateLock) {
            if (gen != generation || !running || !exitVerified) return;
            if (gen == subUpdateGen) return;
            subUpdateGen = gen;
        }
        if (subUpdateTryGen != gen) {
            subUpdateTryGen = gen;
            subUpdateTries = 0;
        }
        if (subUpdateTries >= SUB_UPDATE_MAX_TRIES) return;
        subUpdateTries++;
        logEvent("[subs] auto-update after successful connection ("
                + engineKey + ", try " + subUpdateTries + ")");
        boolean started = SubUpdater.refreshAsync(this, true,
                (ok, summary, total) -> {
                    if (!ok && subUpdateTries < SUB_UPDATE_MAX_TRIES) {
                        // Let the next watchdog verification retry.
                        subUpdateGen = -1;
                    }
                });
        if (!started) subUpdateGen = -1; // manual refresh running
    }
    private boolean cutRecorded = false;
    private boolean tunReplaced = false;
    // Previous running engine kept alive during a manual Firefox
    // switch so Mozilla control-plane can ride its SOCKS (issue 12);
    // restored untouched if Firefox fails before replacing the TUN.
    private boolean hasPrev = false;
    private String prevEngineKey = "", prevEngineLabel = "";
    private String prevConnectedName = "", prevEndpoint = "";
    private String prevExitIp = "", prevExitLoc = "";
    private long prevPingMs = -1, prevConnectedSince = 0;
    private boolean prevExitVerified = false;
    private long prevLastVerifiedAt = 0;

    /** User cancel, distinct from a connect error: never shown as
     *  lastError, never persisted as an engine failure. */
    public static final class CancelledException extends Exception {
        public CancelledException() { super(I18n.t("اتصال توسط کاربر لغو شد")); }
    }

    private boolean isCurrent(long gen) {
        return gen == generation && !stopRequested;
    }

    private void checkCancelled(long gen) throws CancelledException {
        if (!isCurrent(gen)) throw new CancelledException();
    }

    /** Milliseconds left in a connect deadline; Long.MAX_VALUE
     *  when there is none (manual connect, deadlineMs == 0). */
    private static long remainingMs(long deadlineAtMs) {
        return deadlineAtMs <= 0 ? Long.MAX_VALUE
                : deadlineAtMs - System.currentTimeMillis();
    }

    private static String deadlineExceededText() {
        return I18n.EN
                ? "Auto connect timed out (120s budget for all engines)"
                : "اتصال هوشمند در مهلت ۱۲۰ ثانیه‌ای همه‌ی موتورها تمام نشد";
    }

    private String unverifiedStatusText() {
        String base = I18n.t("متصل است؛ خروجی تأیید نشده — در حال بررسی");
        if (lastVerifiedAt <= 0) return base;
        String ts = new java.text.SimpleDateFormat("HH:mm:ss",
                java.util.Locale.US).format(new java.util.Date(lastVerifiedAt));
        return base + I18n.t(" · آخرین تأیید ") + ts;
    }

    /** Independent exit probe answered: green + save last-ok now. */
    private boolean markVerified(long gen) {
        synchronized (stateLock) {
            if (gen != generation) return false;
            exitVerified = true;
            exitChecking = false;
            lastVerifiedAt = System.currentTimeMillis();
            if (pendingSave && engineKey != null && !engineKey.isEmpty()) {
                Store.saveLastOk(this, pendingNetKey, engineKey, endpoint);
                pendingSave = false;
            }
        }
        // Watchdog promotion to verified = successful connection.
        maybeAutoUpdateSubs(gen);
        return true;
    }

    private void markUnverified(long gen) {
        synchronized (stateLock) {
            if (gen == generation) exitVerified = false;
        }
    }

    /**
     * Is the authenticated SOCKS5 inbound really answering on this
     * local port? Offers ONLY username/password (0x02) and completes
     * the RFC 1929 handshake with the current ChainAuth credentials:
     * a no-auth greeting would be refused by the v4.5 inbound, and
     * accepting a no-auth answer here would hide a broken auth
     * config. Used for the Xray SOCKS inbound (ConfigBuilder
     * .SOCKS_PORT) liveness checks.
     */
    static boolean socksListening(int port) {
        String user = ChainAuth.user();
        String pass = ChainAuth.pass();
        if (user == null || user.isEmpty() || pass == null || pass.isEmpty()) {
            return false;
        }
        try (java.net.Socket sock = new java.net.Socket()) {
            sock.connect(new java.net.InetSocketAddress("127.0.0.1", port), 400);
            sock.setSoTimeout(400);
            java.io.OutputStream out = sock.getOutputStream();
            java.io.InputStream in = sock.getInputStream();
            out.write(new byte[]{5, 1, 2});
            out.flush();
            if (in.read() != 5 || in.read() != 2) return false;
            byte[] u = user.getBytes(StandardCharsets.UTF_8);
            byte[] pw = pass.getBytes(StandardCharsets.UTF_8);
            java.io.ByteArrayOutputStream auth =
                    new java.io.ByteArrayOutputStream();
            auth.write(1);
            auth.write(u.length);
            auth.write(u, 0, u.length);
            auth.write(pw.length);
            auth.write(pw, 0, pw.length);
            out.write(auth.toByteArray());
            out.flush();
            return in.read() == 1 && in.read() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    // ---- traffic counters for the home speed card ----
    // libv2ray CoreController.queryAllOutboundTrafficStats() exists
    // in the bundled classes.jar (checked with javap) and returns
    // "tag,direction,value;..." for the outbound counters, RESETting
    // them on every query. ConfigBuilder already enables
    // statsOutboundUplink/Downlink. We accumulate the "proxy"
    // outbound (the VPN path; direct/block/dns-out are not tunnel
    // traffic) into session totals and derive bytes/sec between
    // polls. Polling is throttled and single-locked because a query
    // consumes the counters: two unsynchronized pollers would each
    // see only part of the traffic. If the stats API ever returns
    // nothing (stats manager not initialised), totals stay at the
    // TrafficStats UID fallback below — never invented numbers.
    private static volatile CoreController activeController;
    private static volatile long xrayUpTotal = 0;
    private static volatile long xrayDownTotal = 0;
    private static volatile long uploadBps = 0;
    private static volatile long downloadBps = 0;
    private static volatile boolean xrayStatsSeen = false;
    private static long lastStatsPollAt = 0;
    private static long lastStatsUpTotal = 0;
    private static long lastStatsDownTotal = 0;
    private static final Object statsLock = new Object();

    /** Parse one queryAllOutboundTrafficStats() payload, adding the
     *  proxy outbound's uplink/downlink into upDown[0]/[1].
     *  Package-private for tests. Returns true if any proxy counter
     *  was present. */
    static boolean parseOutboundStats(String payload, long[] upDown) {
        if (payload == null || payload.isEmpty() || upDown == null
                || upDown.length < 2) return false;
        boolean seen = false;
        for (String entry : payload.split(";")) {
            String[] f = entry.trim().split(",");
            if (f.length != 3 || !"proxy".equals(f[0])) continue;
            long value;
            try {
                value = Long.parseLong(f[2].trim());
            } catch (NumberFormatException e) {
                continue;
            }
            if (value < 0) continue;
            if ("uplink".equals(f[1])) { upDown[0] += value; seen = true; }
            else if ("downlink".equals(f[1])) { upDown[1] += value; seen = true; }
        }
        return seen;
    }

    /** Poll the core counters (throttled to ~2/s) and refresh the
     *  session totals + current rates. Safe to call from the UI. */
    public static void pollTrafficStats() {
        CoreController c = activeController;
        if (c == null || !running) return;
        synchronized (statsLock) {
            long now = System.currentTimeMillis();
            if (now - lastStatsPollAt < 500) return;
            String payload;
            try {
                payload = c.queryAllOutboundTrafficStats();
            } catch (Throwable t) {
                return; // keep fallback counters, never crash the UI
            }
            long[] delta = new long[2];
            if (!parseOutboundStats(payload, delta)) {
                // Empty payload is normal between bursts once stats
                // have been seen; before that it means "not ready".
                if (xrayStatsSeen) lastStatsPollAt = now;
                return;
            }
            xrayStatsSeen = true;
            xrayUpTotal += delta[0];
            xrayDownTotal += delta[1];
            if (lastStatsPollAt > 0 && now > lastStatsPollAt) {
                double sec = (now - lastStatsPollAt) / 1000.0;
                uploadBps = Math.round(
                        (xrayUpTotal - lastStatsUpTotal) / sec);
                downloadBps = Math.round(
                        (xrayDownTotal - lastStatsDownTotal) / sec);
            }
            lastStatsUpTotal = xrayUpTotal;
            lastStatsDownTotal = xrayDownTotal;
            lastStatsPollAt = now;
        }
    }

    private static void resetTrafficStats() {
        synchronized (statsLock) {
            xrayUpTotal = 0;
            xrayDownTotal = 0;
            uploadBps = 0;
            downloadBps = 0;
            xrayStatsSeen = false;
            lastStatsPollAt = 0;
            lastStatsUpTotal = 0;
            lastStatsDownTotal = 0;
        }
    }

    /** Session upload bytes through the proxy outbound (falls back
     *  to UID TrafficStats until the core stats answer). */
    public static long uploadBytes() {
        pollTrafficStats();
        if (xrayStatsSeen) return xrayUpTotal;
        long tx = TrafficStats.getUidTxBytes(Process.myUid());
        return tx == TrafficStats.UNSUPPORTED ? 0 : Math.max(0, tx - baseTx);
    }

    public static long downloadBytes() {
        pollTrafficStats();
        if (xrayStatsSeen) return xrayDownTotal;
        long rx = TrafficStats.getUidRxBytes(Process.myUid());
        return rx == TrafficStats.UNSUPPORTED ? 0 : Math.max(0, rx - baseRx);
    }

    /** Current rates in bytes/sec from core counters; 0 until two
     *  polls have landed (honest zero, not an estimate). */
    public static long uploadBytesPerSec() {
        pollTrafficStats();
        return xrayStatsSeen ? uploadBps : 0;
    }

    public static long downloadBytesPerSec() {
        pollTrafficStats();
        return xrayStatsSeen ? downloadBps : 0;
    }

    /** One diagnostics line; no credentials, no invented numbers. */
    public static String trafficStatsLine() {
        pollTrafficStats();
        return "xray-stats proxy up=" + uploadBytes()
                + " down=" + downloadBytes()
                + " upBps=" + uploadBytesPerSec()
                + " downBps=" + downloadBytesPerSec()
                + (xrayStatsSeen ? " (core counters)"
                                  : " (TrafficStats fallback)");
    }

    // ---- network-change auto-reconnect ----
    // While the tunnel is up, a change of the underlying network
    // (Wi-Fi <-> mobile data, Wi-Fi AP switch) usually kills the
    // core's sockets silently: the exit watchdog would only mark
    // it unverified. Watch non-VPN internet networks instead and
    // reconnect the same engine once, debounced, on the new
    // network. Generation-safe: the debounced runnable re-checks
    // generation/running/connecting and the signature before
    // acting, so a user stop or a newer connect cancels it.

    @Override
    public void onCreate() {
        super.onCreate();
        registerNetworkCallback();
    }

    private void registerNetworkCallback() {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null || netCallback != null) return;
            NetworkRequest request = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build();
            netCallback = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) {
                    onUnderlyingNetwork(network, true);
                }
                @Override public void onLost(Network network) {
                    onUnderlyingNetwork(network, false);
                }
                @Override public void onCapabilitiesChanged(
                        Network network, NetworkCapabilities caps) {
                    onUnderlyingNetwork(network, true);
                }
            };
            cm.registerNetworkCallback(request, netCallback);
        } catch (Exception e) {
            Log.w(TAG, "network callback registration failed", e);
            netCallback = null;
        }
    }

    private void unregisterNetworkCallback() {
        if (pendingReconnect != null) {
            netHandler.removeCallbacks(pendingReconnect);
            pendingReconnect = null;
        }
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    getSystemService(CONNECTIVITY_SERVICE);
            if (cm != null && netCallback != null) {
                cm.unregisterNetworkCallback(netCallback);
            }
        } catch (Exception ignored) {
        }
        netCallback = null;
    }

    /** Best underlying network signature: Wi-Fi/Ethernet preferred
     *  over cellular over anything else, by network handle, so a
     *  cellular network merely appearing next to Wi-Fi is not a
     *  "change", but losing Wi-Fi (or switching AP) is. */
    private String currentNetSignature() {
        synchronized (netLock) {
            Network best = null;
            int bestScore = -1;
            for (Map.Entry<Network, Integer> e : underlyingNets.entrySet()) {
                if (e.getValue() > bestScore) {
                    bestScore = e.getValue();
                    best = e.getKey();
                }
            }
            return best == null ? ""
                    : best.getNetworkHandle() + "/" + bestScore;
        }
    }

    private void onUnderlyingNetwork(Network network, boolean available) {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    getSystemService(CONNECTIVITY_SERVICE);
            NetworkCapabilities caps = cm == null ? null
                    : cm.getNetworkCapabilities(network);
            if (caps != null && caps.hasTransport(
                    NetworkCapabilities.TRANSPORT_VPN)) {
                return; // our own TUN is not an underlying network
            }
            synchronized (netLock) {
                if (!available) {
                    underlyingNets.remove(network);
                } else {
                    int score = 1;
                    if (caps != null && (caps.hasTransport(
                                    NetworkCapabilities.TRANSPORT_WIFI)
                            || caps.hasTransport(
                                    NetworkCapabilities.TRANSPORT_ETHERNET))) {
                        score = 3;
                    } else if (caps != null && caps.hasTransport(
                            NetworkCapabilities.TRANSPORT_CELLULAR)) {
                        score = 2;
                    }
                    underlyingNets.put(network, score);
                }
            }
        } catch (Exception e) {
            return;
        }
        if (!running || connecting) return;
        String now = currentNetSignature();
        if (now.isEmpty() || now.equals(connectedNetSignature)) return;
        if (connectedNetSignature.isEmpty()) {
            // No baseline was recorded at connect time (callback
            // had not delivered yet): adopt this as the baseline
            // instead of reconnecting spuriously.
            connectedNetSignature = now;
            return;
        }
        scheduleNetworkReconnect(now);
    }

    private void scheduleNetworkReconnect(final String newSignature) {
        final long gen = generation;
        if (pendingReconnect != null) {
            netHandler.removeCallbacks(pendingReconnect);
        }
        pendingReconnect = () -> {
            pendingReconnect = null;
            // Generation-safe: a stop/new connect since scheduling,
            // a connect already in flight, or the network settling
            // back to the connected one all cancel the reconnect.
            if (gen != generation || !running || connecting) return;
            if (!newSignature.equals(currentNetSignature())
                    || newSignature.equals(connectedNetSignature)) return;
            if (lastEngine.isEmpty()) return;
            logEvent(I18n.EN
                    ? "Network changed; reconnecting " + lastEngine
                            + " on the new network"
                    : "شبکه عوض شد؛ اتصال دوباره‌ی " + lastEngine
                            + " روی شبکه‌ی جدید");
            setStatus(I18n.EN ? "Network changed; reconnecting…"
                    : "شبکه عوض شد؛ در حال اتصال دوباره…");
            // Replay the same engine/profile/scan, but never a new
            // WARP key or a forced rescan, and never keep the old
            // engine's cores (they are bound to the dead network).
            startConnect(lastEngine, lastLink, lastName, lastScan,
                    false, false, lastPsiphonRegion, true);
        };
        // Debounce: AP switches / radio flaps fire a burst of
        // callbacks; act once the network has settled.
        netHandler.postDelayed(pendingReconnect, 2500);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            requestStop();
            return START_NOT_STICKY;
        }
        if (intent == null) {
            // System restart with no intent: there is no engine to
            // resume (and no TUN permission grant to reuse), so drop
            // the foreground notification and stop instead of
            // lingering as a sticky foreground service doing nothing.
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        psiphonProtocol = PsiphonConfig.normalizePref(
                intent.getStringExtra(EXTRA_PSIPHON_PROTOCOL));
        psiphonWorkers = PsiphonConfig.normalizeWorkers(
                intent.getIntExtra(EXTRA_PSIPHON_WORKERS, 0));
        startConnect(
                str(intent.getStringExtra(EXTRA_ENGINE), "auto"),
                str(intent.getStringExtra(EXTRA_PROFILE_LINK), ""),
                str(intent.getStringExtra(EXTRA_PROFILE_NAME), ""),
                str(intent.getStringExtra(EXTRA_SCAN), "balanced"),
                intent.getBooleanExtra(EXTRA_RESCAN, false),
                intent.getBooleanExtra(EXTRA_NEW_KEY, false),
                str(intent.getStringExtra(EXTRA_PSIPHON_REGION), ""),
                false);
        return START_STICKY;
    }

    /** Claim a generation and start the connect worker.
     *  forceStopPrev (network-change reconnect) disables the
     *  keep-previous-engine Firefox switch path. Returns false when
     *  a connect is already in flight (the request is ignored and
     *  does not claim a generation). */
    private boolean startConnect(final String engineRaw, final String link,
                                 final String name, final String scan,
                                 final boolean rescan, final boolean newKey,
                                 final String psiphonRegion,
                                 final boolean forceStopPrev) {
        // Legacy stored/intent "aether" engine -> masque (v4.6).
        final String engine = ScanPlan.normalizeEngine(engineRaw);
        final long gen;
        synchronized (stateLock) {
            // Guard against a second START racing the connect worker:
            // two workers would fight over the core process and TUN.
            // An ignored START does not claim a generation, so it
            // cannot invalidate the in-flight connect.
            if (connecting) {
                logEvent(I18n.t("درخواست اتصال دوم نادیده گرفته شد؛ اتصال در حال انجام است"));
                return false;
            }
            gen = ++generation;
            currentGeneration = gen;
            stopRequested = false;
            lastEngine = engine;
            lastLink = link;
            lastName = name;
            lastScan = scan;
            lastPsiphonRegion = psiphonRegion;
            // Snapshot a running engine for the Firefox-switch path.
            hasPrev = running && !forceStopPrev;
            if (hasPrev) {
                prevEngineKey = engineKey; prevEngineLabel = engineLabel;
                prevConnectedName = connectedName; prevEndpoint = endpoint;
                prevExitIp = exitIp; prevExitLoc = exitLoc;
                prevPingMs = pingMs; prevConnectedSince = connectedSince;
                prevExitVerified = exitVerified;
                prevLastVerifiedAt = lastVerifiedAt;
            }
            connecting = true;
            running = false;
            exitVerified = false;
            exitChecking = false;
            lastVerifiedAt = 0;
            lastError = "";
            pendingSave = false;
            cutRecorded = false;
            tunReplaced = false;
            scanStageLabel = "";
            scanStageIndex = 0;
            scanStageTotal = 0;
            endpointsSeen = 0;
            startForegroundNotification(I18n.t("در حال اتصال…"));
        }
        worker = new Thread(
                () -> connect(gen, engine, link, name, scan, rescan, newKey,
                        psiphonRegion, forceStopPrev),
                "vpn-connect");
        worker.start();
        return true;
    }

    /** User stop: claim a new generation first so every in-flight
     *  result becomes stale, interrupt the worker, then stop cores
     *  serialized against start/stop transitions. */
    private void requestStop() {
        final long gen;
        Thread w, wd;
        synchronized (stateLock) {
            gen = ++generation;
            currentGeneration = gen;
            stopRequested = true;
            w = worker;
            wd = watchdogThread;
        }
        if (w != null && w != Thread.currentThread()) w.interrupt();
        if (wd != null && wd != Thread.currentThread()) wd.interrupt();
        new Thread(() -> {
            stopAll(gen);
            synchronized (stateLock) {
                // A newer START may have claimed the service meanwhile.
                if (gen == generation) stopSelf();
            }
        }, "vpn-stop").start();
    }

    private static String str(String v, String dflt) {
        return v == null || v.isEmpty() ? dflt : v;
    }

    private void connect(long gen, String engine, String link, String name,
                                      String scan, boolean rescan, boolean newKey,
                                      String psiphonRegion,
                                      boolean forceStopPrev) {
        // Manual Firefox switch from a running (non-Firefox) engine:
        // keep the previous cores up until Firefox has verified its
        // exit, so Mozilla control-plane can ride the previous SOCKS
        // and a Firefox failure restores the previous connection
        // instead of dropping it (issue 12). Every other path stops
        // cores first, as before.
        boolean keepPrev = !forceStopPrev && hasPrev
                && "firefox".equals(engine)
                && !"firefox".equals(prevEngineKey);
        // Auto ladder gets ONE global deadline for every engine and
        // stage together; manual connects are uncapped (0).
        connectStartedAtMs = System.currentTimeMillis();
        stageVerifiedAtMs = 0;
        final long deadlineAtMs = "auto".equals(engine)
                ? System.currentTimeMillis() + AUTO_DEADLINE_MS : 0;
        if (deadlineAtMs > 0) {
            logEvent(I18n.EN
                    ? "Auto connect: 120s global budget for the whole ladder"
                    : "اتصال هوشمند: بودجه‌ی کلی ۱۲۰ ثانیه برای همه‌ی موتورها");
        }
        try {
            checkCancelled(gen);
            // Fresh local SOCKS credentials per connect, so a port/
            // credential pair leaked to another local app dies with
            // the previous session. Exception: the keepPrev Firefox
            // switch, where the previous engine's inbound is still
            // serving the Mozilla control-plane with the OLD
            // credentials — rotating now would break it and the
            // restore-on-failure path. There, rotation happens at
            // TUN replacement (startFirefoxInner), once the previous
            // engine is stopped.
            if (!keepPrev) {
                stopCoresOnly(gen);
                // Rotate only once the old core (expecting the old
                // pair) is stopped, per ChainAuth's contract.
                ChainAuth.regenerate();
            } else {
                logEvent(I18n.t("موتور قبلی تا تأیید خروجی فایرفاکس روشن می‌ماند"));
            }
            App.initCore(this);
            checkCancelled(gen);
            if (newKey) wipeWarpIdentity();

            String netKey = Store.networkKey(this);
            synchronized (stateLock) {
                if (gen == generation) {
                    pendingNetKey = netKey;
                    pendingSave = true; // persisted only after verify
                }
            }
            final String rememberedEngine = ScanPlan.normalizeEngine(
                    Store.lastOkEngine(this, netKey));
            final String rememberedEndpoint = Store.lastOkEndpoint(this, netKey);
            List<String> order = new ArrayList<>();
            if ("auto".equals(engine)) {
                // Start with the engine that last connected on this
                // network type (e.g. Psiphon on Irancell mobile data,
                // where direct MASQUE scans find zero candidates);
                // the normal ladder remains as fallback.
                String remembered = rememberedEngine;
                order.addAll(ScanPlan.autoOrder(!link.isEmpty(), remembered, netKey));
                if (!remembered.isEmpty() && remembered.equals(order.get(0))) {
                    String hint = I18n.t("آخرین اتصال موفق روی این شبکه (")
                            + ScanPlan.networkLabelFa(netKey) + "): "
                            + labelOf(remembered) + I18n.t("؛ اول با همان تلاش می‌شود");
                    logEvent(hint);
                    setStatus(gen, hint);
                }
            } else {
                order.add(engine);
            }
            logEvent(I18n.t("شروع اتصال: موتور=") + engine + I18n.t(" اسکن=") + scan
                    + I18n.t(" شبکه=") + ScanPlan.networkLabelFa(netKey)
                    + (rescan ? I18n.t(" اسکن‌مجدد") : "") + (newKey ? I18n.t(" کلید‌جدید") : ""));

            Exception failure = null;
            for (String mode : order) {
                checkCancelled(gen);
                if (remainingMs(deadlineAtMs) <= 3000) {
                    // Not enough budget left for another engine to
                    // plausibly connect; stop the ladder here with
                    // an honest timeout instead of starting a scan
                    // that cannot finish.
                    logEvent(deadlineExceededText()
                            + " (" + labelOf(mode) + " not started)");
                    failure = new Exception(deadlineExceededText());
                    break;
                }
                if (deadlineAtMs > 0) {
                    logEvent((I18n.EN ? "Auto budget left: "
                                      : "بودجه‌ی باقی‌مانده‌ی اتصال هوشمند: ")
                            + (remainingMs(deadlineAtMs) / 1000) + "s"
                            + " · " + labelOf(mode));
                }
                try {
                    startMode(gen, mode, link, name, scan, rescan,
                            "auto".equals(engine), psiphonRegion,
                            mode.equals(rememberedEngine) ? rememberedEndpoint : "",
                            netKey, keepPrev, deadlineAtMs);
                    failure = null;
                    break;
                } catch (CancelledException cancelled) {
                    throw cancelled;
                } catch (Exception e) {
                    checkCancelled(gen); // stale failure: discard, not an error
                    Log.w(TAG, "mode " + mode + " failed: " + e.getMessage());
                    logEvent(I18n.t("موتور ") + labelOf(mode) + I18n.t(" ناموفق: ") + e.getMessage());
                    failure = e;
                    if (keepPrev && !tunReplaced) {
                        stopFirefoxProxyOnly();
                    } else {
                        stopCoresOnly(gen);
                    }
                    if (!"auto".equals(engine)) break;
                    // A shared generated-config error fails every chained
                    // engine identically; don't burn minutes retrying.
                    if (ScanPlan.isFatalConfigError(e.getMessage())) {
                        logEvent(I18n.t("خطای کانفیگ مشترک؛ تلاش موتورهای بعدی متوقف شد"));
                        break;
                    }
                    setStatus(gen, I18n.t("حالت ") + labelOf(mode)
                            + I18n.t(" جواب نداد؛ تلاش با موتور بعدی…"));
                }
            }
            if (failure != null) throw failure;
            checkCancelled(gen);
            // TTFE for every engine (v4.6): honest label when the
            // tunnel is up but the exit is not verified yet.
            logEvent("TTFE engine=" + engineKey + " net=" + netKey
                    + " ms=" + (System.currentTimeMillis() - connectStartedAtMs)
                    + " verified=" + exitVerified
                    + (endpoint.isEmpty() ? "" : " endpoint=" + endpoint));
            synchronized (stateLock) {
                checkCancelled(gen);
                baseTx = nz(TrafficStats.getUidTxBytes(Process.myUid()));
                baseRx = nz(TrafficStats.getUidRxBytes(Process.myUid()));
                connectedSince = System.currentTimeMillis();
                running = true;
                connecting = false;
                hasPrev = false;
                // Baseline for network-change detection: only a
                // later change away from THIS network reconnects.
                connectedNetSignature = currentNetSignature();
                if (exitVerified) {
                    // Only a verified exit is saved as success.
                    Store.saveLastOk(this, netKey, engineKey, endpoint);
                    pendingSave = false;
                    setStatus(I18n.t("محافظت شده"));
                    startForegroundNotification(engineLabel + " · " + connectedName);
                } else {
                    // Tunnel up but exit unverified: not saved, not
                    // shown protected; watchdog keeps probing and
                    // promotes (and saves) on first verification.
                    logEvent(I18n.t("تونل بالا است ولی خروجی تأیید نشده؛ اتصال موفق ذخیره نشد"));
                    exitChecking = true;
                    setStatus(unverifiedStatusText());
                    startForegroundNotification(unverifiedStatusText()
                            + " · " + engineLabel);
                }
                watchdogThread = new Thread(() -> exitRefreshLoop(gen),
                        "exit-refresh");
                watchdogThread.start();
            }
            // Already verified at connect time: auto-update subs
            // now; if unverified, markVerified does it on promotion.
            maybeAutoUpdateSubs(gen);
        } catch (CancelledException cancelled) {
            // User cancel is not a connect error: no lastError, no
            // failure status. If stale, the stop path owns the state.
            logEvent(I18n.t("اتصال توسط کاربر لغو شد"));
            synchronized (stateLock) {
                if (gen == generation) {
                    connecting = false;
                    running = false;
                    exitVerified = false;
                    exitChecking = false;
                    pendingSave = false;
                    setStatus(I18n.t("قطع است"));
                    stopForeground(true);
                    stopSelf();
                }
            }
        } catch (Throwable t) {
            if (!isCurrent(gen)) return; // stale result: discard silently
            Log.e(TAG, "connect failed", t);
            if (keepPrev && hasPrev && !tunReplaced && prevCoresAlive()) {
                restorePrev(gen, t);
                return;
            }
            stopCoresOnly(gen);
            synchronized (stateLock) {
                if (gen != generation) return;
                running = false;
                connecting = false;
                exitVerified = false;
                exitChecking = false;
                pendingSave = false;
                hasPrev = false;
                connectedSince = 0;
                lastError = t.getMessage() == null ? t.toString() : t.getMessage();
                setStatus(I18n.t("اتصال ناموفق"));
                stopForeground(true);
                stopSelf();
            }
        }
    }

    private boolean prevCoresAlive() {
        return controller != null || tunInterface != null || aetherAlive();
    }

    /** Firefox switch failed before replacing the TUN: the previous
     *  engine never stopped, so restore its state honestly. */
    private void restorePrev(long gen, Throwable failure) {
        synchronized (stateLock) {
            if (gen != generation) return;
        }
        stopFirefoxProxyOnly(); // outside stateLock
        synchronized (stateLock) {
            if (gen != generation) return;
            engineKey = prevEngineKey;
            engineLabel = prevEngineLabel;
            connectedName = prevConnectedName;
            endpoint = prevEndpoint;
            exitIp = prevExitIp;
            exitLoc = prevExitLoc;
            pingMs = prevPingMs;
            connectedSince = prevConnectedSince;
            exitVerified = prevExitVerified;
            lastVerifiedAt = prevLastVerifiedAt;
            exitChecking = !exitVerified;
            pendingSave = false;
            hasPrev = false;
            running = true;
            connecting = false;
            lastError = "";
            connectedNetSignature = currentNetSignature();
            logEvent(I18n.t("فایرفاکس وصل نشد؛ اتصال قبلی برقرار ماند: ")
                    + (failure.getMessage() == null
                            ? failure.toString() : failure.getMessage()));
            setStatus(exitVerified ? I18n.t("محافظت شده")
                    : unverifiedStatusText());
            startForegroundNotification(engineLabel + " · " + connectedName);
            watchdogThread = new Thread(() -> exitRefreshLoop(gen),
                    "exit-refresh");
            watchdogThread.start();
        }
    }

    private static long nz(long v) {
        return v == TrafficStats.UNSUPPORTED ? 0 : v;
    }

    public static String labelOf(String mode) {
        switch (ScanPlan.normalizeEngine(mode)) {
            case "masque": return "WARP · MASQUE";
            case "warp": return "WARP · WireGuard";
            case "psiphon": return I18n.t("سایفون");
            case "psiphon-warp": return I18n.t("سایفون روی وارپ");
            case "warp-psiphon": return I18n.t("وارپ روی سایفون");
            case "xray": return "Xray";
            case "firefox": return I18n.t("فایرفاکس");
            default: return mode;
        }
    }

    private void startMode(long gen, String modeRaw, String link, String name,
                           String scan, boolean rescan, boolean strict,
                           String psiphonRegion, String rememberedEndpoint,
                           String netKey, boolean keepPrev, long deadlineAtMs)
            throws Exception {
        checkCancelled(gen);
        // Legacy aether -> masque; final for the register lambda.
        final String mode = ScanPlan.normalizeEngine(modeRaw);
        engineKey = mode;
        engineLabel = labelOf(mode); // live home display per stage
        endpoint = "";
        exitIp = "";
        exitLoc = "";
        pingMs = -1;
        exitVerified = false;
        exitChecking = false;
        if ("xray".equals(mode)) {
            if (link.isEmpty()) throw new Exception(I18n.t("اول یک کانفیگ Xray اضافه کن"));
            setStatus(gen, I18n.t("در حال اتصال با Xray…"));
            LinkParser.Parsed parsed = LinkParser.parse(link);
            String config = ConfigBuilder.buildVpnConfig(parsed.outbound);
            endpoint = parsed.address + ":" + parsed.port;
            startTun(gen, config, name.isEmpty() ? parsed.name : name);
            engineLabel = "Xray · " + parsed.protocol.toUpperCase();
            connectedName = name.isEmpty() ? parsed.name : name;
            // Strict verify, manual and auto alike: auto moves to the
            // next engine; manual keeps the tunnel up but unverified
            // (not saved, not shown protected) until the watchdog's
            // exit probe answers.
            int verifyMs = (int) Math.min(20000,
                    Math.max(1000, remainingMs(deadlineAtMs)));
            if (!verifyExit(gen, ConfigBuilder.SOCKS_PORT, verifyMs)) {
                if (strict) {
                    throw new Exception(I18n.t("خروجی Xray پاسخ نداد"));
                }
                markUnverified(gen);
                logEvent(I18n.t("خروجی Xray تأیید نشد؛ تونل بالا است ولی محافظت‌شده حساب نمی‌شود"));
            }
            return;
        }

        if ("firefox".equals(mode)) {
            startFirefox(gen, netKey, keepPrev);
            return;
        }

        // Aether-backed modes. Psiphon modes (core flags --psiphon-only /
        // --psiphon chain / --psiphon-reverse, psiphon-tunnel-core bundled
        // as libpsiphon.so in nativeLibraryDir):
        //  psiphon      plain Psiphon on --bind, no WARP key/scan at all
        //  psiphon-warp Psiphon inside MASQUE/WARP, served on --psiphon-bind
        //  warp-psiphon MASQUE dialled through Psiphon; registration too
        List<String> modeFlags = new ArrayList<>();
        // Free local ports per run (LML-VPN does the same): a fixed port
        // held by another VPN app made the core die on bind.
        // One reservation set for all four: freePort closes its
        // probe socket immediately, so independent calls could hand
        // back the SAME port twice and the core would die on bind.
        Set<Integer> usedPorts = new HashSet<>();
        int aetherSocks = freePort(usedPorts);
        int aetherHttp = freePort(usedPorts);
        int psiphonSocks = freePort(usedPorts);
        int psiphonHttp = freePort(usedPorts);
        int socksPort = aetherSocks;
        int probeHttpPort = aetherHttp;
        switch (mode) {
            case "warp": modeFlags.add("--wg"); break;
            case "psiphon":
                modeFlags.add("--psiphon-only");
                modeFlags.add("--psiphon-http");
                modeFlags.add("127.0.0.1:" + psiphonHttp);
                probeHttpPort = psiphonHttp;
                break;
            case "psiphon-warp":
                modeFlags.add("--masque");
                modeFlags.add("--psiphon");
                modeFlags.add("--psiphon-bind");
                modeFlags.add("127.0.0.1:" + psiphonSocks);
                modeFlags.add("--psiphon-http");
                modeFlags.add("127.0.0.1:" + psiphonHttp);
                socksPort = psiphonSocks;
                probeHttpPort = psiphonHttp;
                break;
            case "warp-psiphon":
                modeFlags.add("--masque");
                modeFlags.add("--psiphon-reverse");
                modeFlags.add("--psiphon-bind");
                modeFlags.add("127.0.0.1:" + psiphonSocks);
                break;
            default: modeFlags.add("--masque"); break;
        }
        if (mode.startsWith("psiphon") || "warp-psiphon".equals(mode)) {
            File psi = new File(getApplicationInfo().nativeLibraryDir, "libpsiphon.so");
            logEvent(I18n.t("باینری سایفون: ") + (psi.exists()
                    ? I18n.t("موجود (") + (psi.length() / 1048576) + I18n.t(" مگابایت)") : I18n.t("پیدا نشد!")));
            if (!psi.exists()) {
                throw new Exception(I18n.t("باینری سایفون داخل اپ پیدا نشد؛ اپ را حذف و دوباره نصب کن"));
            }
        }
        // Provision the WARP key on its own, so a blocked
        // registration API is reported as exactly that instead of
        // a generic scan failure — but in parallel with stage
        // preparation + the SNI probe below (v4.6), not serially
        // on the critical path. Joined before any stage runs;
        // registerLock inside ensureIdentity prevents a second
        // registration racing the same identity files.
        // Psiphon-only needs no key at all.
        Thread registerThread = null;
        final Exception[] registerFailure = new Exception[1];
        if (ScanPlan.needsIdentity(mode)) {
            registerThread = new Thread(() -> {
                try {
                    ensureIdentity(gen, mode, deadlineAtMs);
                } catch (Exception e) {
                    registerFailure[0] = e;
                }
            }, "warp-register");
            registerThread.setDaemon(true);
            registerThread.start();
        }
        List<ScanPlan.Stage> stages = new ArrayList<>(
                ScanPlan.stages(mode, scan, rescan, strict));
        // v4.6 peer-first: warm cache, then remembered gateway,
        // then the fixed short peer list — all dialled directly
        // (--peer skips the core's gateway scan) with short caps
        // BEFORE the scan stages, which remain as fallback.
        // Rescan keeps its meaning: scan only, no remembered dial.
        if (!rescan) {
            List<ScanPlan.Stage> front = new ArrayList<>();
            List<String> exclude = new ArrayList<>();
            WarpFast.Warm warm = WarpFast.load(this, netKey);
            if (warm.fresh(System.currentTimeMillis())
                    && ("masque".equals(mode) || "psiphon-warp".equals(mode)
                        || "warp".equals(mode))) {
                // Canary only where TCP means something (H2); a
                // dead warm peer is skipped instead of burning
                // its stage budget. UDP transports trust the cap.
                boolean canaryOk = !"h2".equals(warm.transport)
                        || SniProbe.canaryTcp(warm.peer, 800);
                if (canaryOk) {
                    ScanPlan.Stage warmStage = ScanPlan.warmStage(mode, warm);
                    if (warmStage != null) {
                        front.add(warmStage);
                        exclude.add(warm.peer);
                        logEvent(I18n.t("endpoint تأییدشده‌ی اخیر این شبکه اول امتحان می‌شود: ")
                                + warm.peer + " (" + warm.transport + ")");
                    }
                } else {
                    logEvent(I18n.t("endpoint ذخیره‌شده‌ی اخیر پاسخ نداد؛ رد شد: ")
                            + warm.peer);
                }
            }
            ScanPlan.Stage peer = ScanPlan.peerStage(mode, rememberedEndpoint);
            if (peer != null && !exclude.contains(rememberedEndpoint.trim())) {
                front.add(peer);
                exclude.add(rememberedEndpoint.trim());
                logEvent(I18n.t("endpoint ذخیره‌شده‌ی این شبکه اول امتحان می‌شود: ")
                        + rememberedEndpoint);
            }
            List<String> transports = WarpFast.transportOrder(netKey,
                    WarpFast.lastWinTransport(this, netKey),
                    WarpFast.h2Streak(this, netKey),
                    WarpFast.lastH2WinMs(this, netKey),
                    System.currentTimeMillis());
            List<ScanPlan.Stage> peerFirst = ScanPlan.peerFirstStages(mode,
                    assignedEndpoint(mode), exclude, transports, strict);
            front.addAll(peerFirst);
            if (!peerFirst.isEmpty()) {
                logEvent(I18n.t("اتصال مستقیم به endpointهای شناخته‌شده قبل از اسکن (")
                        + peerFirst.size() + I18n.t(" تلاش کوتاه، اول ")
                        + transports.get(0) + ")");
            }
            stages.addAll(0, front);
        }
        // v3.1 arman idea: parallel SNI probe + gateway pre-check.
        if ("masque".equals(mode) || "psiphon-warp".equals(mode)) {
            try {
                String rememberedSni = getSharedPreferences("hamid_xray", MODE_PRIVATE)
                        .getString("sni_ok_" + netKey, "");
                // v4.3: fastest known path first (LML idea, ideas
                // only) — a name that already worked on this network
                // is trusted at once; probing again only delayed
                // every repeat connect. If it has gone stale, the
                // fragment/plain stages still follow.
                String winner;
                if (!SniProbe.shouldProbe(rememberedSni)) {
                    winner = rememberedSni.trim();
                    logEvent(I18n.t("SNI ذخیره‌شده‌ی این شبکه بدون پروب دوباره استفاده شد: ")
                            + winner);
                } else {
                    setStatus(gen, I18n.t("بررسی سریع SNIها…"));
                    // SniProbe dials the gateway directly (no local
                    // SOCKS), so no ChainAuth credentials apply;
                    // only its budget is capped by the deadline.
                    int sniBudget = (int) Math.min(4000,
                            Math.max(500, remainingMs(deadlineAtMs)));
                    winner = SniProbe.probe(SniProbe.GATEWAY,
                            SniProbe.SNI_LIST, sniBudget, 1500);
                }
                if (winner != null && !winner.isEmpty()) {
                    logEvent(I18n.t("SNI برنده: ") + winner);
                    getSharedPreferences("hamid_xray", MODE_PRIVATE).edit()
                            .putString("sni_ok_" + netKey, winner).apply();
                    for (ScanPlan.Stage st : stages) {
                        if (st.sniLocked) continue; // warm SNI stays
                        int idx = st.extraArgs.indexOf("--masque-sni");
                        if (idx >= 0 && idx + 1 < st.extraArgs.size()) {
                            st.extraArgs.set(idx + 1, winner);
                        }
                    }
                } else {
                    logEvent(I18n.t("پروب SNI جوابی نداد؛ اسکن معمول ادامه دارد"));
                }
            } catch (Exception e) {
                Log.w(TAG, "sni probe", e);
            }
        }
        // Registration ran in parallel with preparation above;
        // stages must not start before the identity exists.
        if (registerThread != null) {
            try {
                registerThread.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CancelledException();
            }
            if (registerFailure[0] instanceof CancelledException) {
                throw (CancelledException) registerFailure[0];
            }
            checkCancelled(gen);
            // Fresh registration may have just written the
            // assigned endpoint; if it was not in the peer list
            // built before registration finished, dial it first.
            if (!rescan) {
                String assigned = assignedEndpoint(mode);
                boolean present = false;
                List<String> existing = new ArrayList<>();
                for (ScanPlan.Stage st : stages) {
                    if (!st.peer.isEmpty()) existing.add(st.peer);
                    if (assigned != null && assigned.equals(st.peer)) {
                        present = true;
                    }
                }
                if (assigned != null && !present) {
                    List<String> exclude = new ArrayList<>(existing);
                    for (String fixed : WarpFast.FIXED_PEERS) {
                        exclude.add(fixed);
                    }
                    List<ScanPlan.Stage> only = ScanPlan.peerFirstStages(
                            mode, assigned, exclude,
                            WarpFast.transportOrder(netKey,
                                    WarpFast.lastWinTransport(this, netKey),
                                    WarpFast.h2Streak(this, netKey),
                                    WarpFast.lastH2WinMs(this, netKey),
                                    System.currentTimeMillis()),
                            strict);
                    // Keep warm/remembered first; assigned next.
                    int at = 0;
                    while (at < stages.size()
                            && !stages.get(at).peer.isEmpty()
                            && at < 2) at++;
                    stages.addAll(Math.min(at, stages.size()), only);
                    if (!only.isEmpty()) {
                        logEvent(I18n.t("endpoint ثبت‌شده اول امتحان می‌شود: ")
                                + assigned);
                    }
                }
            }
        }
        checkCancelled(gen);
        Exception stageFailure = runStages(gen, mode, modeFlags, stages, psiphonRegion,
                aetherSocks, aetherHttp, probeHttpPort, socksPort,
                ScanPlan.usesPsiphonRegion(mode)
                        && psiphonRegion != null && !psiphonRegion.isEmpty()
                        ? ScanPlan.regionFirstPassCapMs(mode, strict) : 0,
                deadlineAtMs, netKey);
        if (stageFailure != null && isCurrent(gen)
                && ScanPlan.usesPsiphonRegion(mode)
                && psiphonRegion != null && !psiphonRegion.isEmpty()) {
            // Chosen Psiphon country (US/CA/FR/SE/CH have fewer
            // servers) did not connect in bounded time: retry once
            // with auto region instead of hanging/failing outright.
            String note = I18n.t("کشور انتخابی سایفون (") + ScanPlan.regionLabelFa(psiphonRegion)
                    + I18n.t(") در دسترس نبود؛ تلاش دوباره با کشور خودکار…");
            logEvent(note);
            setStatus(gen, note);
            stageFailure = remainingMs(deadlineAtMs) <= 5000
                    ? stageFailure
                    : runStages(gen, mode, modeFlags, stages, "",
                            aetherSocks, aetherHttp, probeHttpPort, socksPort,
                            0, deadlineAtMs, netKey);
            if (stageFailure == null) {
                logEvent(I18n.t("با کشور خودکار سایفون وصل شد"));
            }
        }
        if (stageFailure != null) {
            throw new Exception(ScanPlan.explainFailure(labelOf(mode), logTail)
                    + "\n(" + stageFailure.getMessage() + ")");
        }
        checkCancelled(gen);
        // No ChainAuth credentials on THIS chain: the outbound
        // target is the Aether/Psiphon core's own SOCKS server,
        // which does not do username/password auth — offering
        // credentials there would break a proven path. ChainAuth
        // protects the Xray SOCKS inbound and the Firefox proxy
        // (see the Firefox chain below); null user/pass is
        // ConfigBuilder's documented no-auth outbound.
        String config = ConfigBuilder.buildSocksChainConfig(
                socksPort, false, null, null);
        startTun(gen, config, labelOf(mode));
        engineLabel = labelOf(mode);
        connectedName = NetUtil.countryFa(exitLoc)
                + (endpoint.isEmpty() ? "" : " · " + endpoint);
    }

    /** Firefox engine: auth -> Guardian pass -> server probe -> SOCKS5 -> TUN.
     *  v3.2: every stage logged + stage-tagged error persisted for panel/diag.
     *  v3.3: Store country/last-error APIs, grouped probing with honest
     *  counts, previous-engine control-plane only when it really is
     *  still running (keepPrev), CONNECT attempt chain in the error. */
    private void startFirefox(long gen, String netKey, boolean keepPrev)
            throws Exception {
        try {
            startFirefoxInner(gen, netKey, keepPrev);
            firefoxLastError = "";
            Store.clearFirefoxLastError(this);
        } catch (CancelledException cancelled) {
            throw cancelled; // user cancel is not a Firefox failure
        } catch (Exception e) {
            checkCancelled(gen);
            firefoxLastError = e.getMessage() == null ? e.toString() : e.getMessage();
            Store.setFirefoxLastError(this, firefoxLastError);
            logEvent(I18n.t("فایرفاکس ناموفق: ") + firefoxLastError);
            throw e;
        }
    }

    private void startFirefoxInner(long gen, String netKey, boolean keepPrev)
            throws Exception {
        // Control-plane may ride the previous engine's local SOCKS —
        // but only when that engine was deliberately kept running
        // (keepPrev) AND its SOCKS really answers. In every other
        // path cores were stopped first, so claiming a previous-engine
        // fallback would be false; go direct and say so in the log.
        boolean prevSocks = keepPrev && socksListening(ConfigBuilder.SOCKS_PORT);
        FirefoxAuth.controlSocksPort = prevSocks ? ConfigBuilder.SOCKS_PORT : 0;
        logEvent("[firefox:control] " + (prevSocks
                ? I18n.t("مسیر کنترل موزیلا از موتور قبلی (SOCKS محلی) می‌گذرد")
                : I18n.t("مسیر کنترل موزیلا مستقیم است؛ موتور قبلی روشن نیست")));
        firefoxSessionToken = Store.firefoxSession(this);
        logEvent("[firefox:login] " + (FirefoxAuth.isSessionToken(firefoxSessionToken)
                ? I18n.t("نشست موزیلا موجود است") : I18n.t("نشست موزیلا نیست")));
        if (!FirefoxAuth.isSessionToken(firefoxSessionToken)) {
            throw new FirefoxAuth.StageException("login", 0,
                    I18n.t("اول از صفحه‌ی موتورها با حساب موزیلا وارد شو"));
        }
        checkCancelled(gen);
        setStatus(gen, I18n.t("در حال ورود به فایرفاکس…"));
        firefoxAccessToken = FirefoxAuth.mintAccessToken(firefoxSessionToken);
        logEvent("[firefox:token] OK");
        checkCancelled(gen);
        firefoxPass = FirefoxAuth.fetchPass(firefoxAccessToken);
        firefoxQuota = FirefoxAuth.quotaText(firefoxPass);
        logEvent("[firefox:guardian] OK · " + I18n.t("سهمیه: ") + firefoxQuota);
        checkCancelled(gen);
        setStatus(gen, I18n.t("گرفتن لیست سرورهای فایرفاکس…"));
        java.util.List<FirefoxServers.Server> all = FirefoxServers.fetch();
        String country = Store.firefoxCountry(this);
        String remembered = getSharedPreferences("hamid_xray", MODE_PRIVATE)
                .getString("firefox_server_" + netKey, "");
        java.util.List<FirefoxServers.Server> cands =
                FirefoxServers.candidates(all, country, remembered);
        boolean countryMissing = !country.isEmpty()
                && !cands.isEmpty() && !country.equalsIgnoreCase(cands.get(0).country)
                && all.stream().noneMatch(srv -> country.equalsIgnoreCase(srv.country));
        logEvent("[firefox:servers] " + all.size() + " total, " + cands.size()
                + " candidates" + (country.isEmpty() ? "" : " country=" + country)
                + (countryMissing
                        ? " " + I18n.t("(کشور انتخابی سروری ندارد؛ همه‌ی کشورها بررسی می‌شوند)")
                        : ""));
        if (cands.isEmpty()) throw new FirefoxAuth.StageException("servers", 0,
                I18n.t("کشور انتخابی سرور قابل استفاده‌ای ندارد؛ کشور دیگری انتخاب کن"));
        checkCancelled(gen);
        setStatus(gen, I18n.t("بررسی سرورهای فایرفاکس…"));
        // Probe in groups of 12, continuing to the next group while
        // fewer than 6 answer, within a 25 s budget (issue 9).
        FirefoxServers.RankResult rr =
                FirefoxServers.rankGrouped(cands, 12, 4000, 25000, 6);
        java.util.List<FirefoxServers.Server> ranked = rr.ranked;
        logEvent("[firefox:probe] " + rr.reachable + "/" + rr.probed
                + " reachable (probed " + rr.probed + "/" + rr.total
                + " in " + rr.groups + " group(s))"
                + (ranked.isEmpty() || ranked.get(0).probeMs < 0 ? ""
                   : " best=" + ranked.get(0).key()
                     + " " + ranked.get(0).probeMs + "ms"));
        if (rr.reachable == 0) throw new FirefoxAuth.StageException("probe", 0,
                I18n.t("هیچ سرور فایرفاکسی روی این شبکه پاسخ نداد؛ شبکه را عوض کن")
                + " (" + rr.reachable + "/" + rr.probed
                + I18n.t(" از ") + rr.total + ")");
        Exception failure = null;
        int attempts = 0;
        for (FirefoxServers.Server srv : ranked) {
            if (srv.probeMs < 0 || attempts >= 6) break;
            attempts++;
            checkCancelled(gen);
            boolean tunAttempted = false;
            try {
                logEvent("[firefox:connect] try " + srv.key() + " (" + srv.country
                        + ", probe " + srv.probeMs + "ms)");
                firefoxProxy = new FirefoxProxy(srv, new FirefoxProxy.PassProvider() {
                    public String passToken() throws Exception {
                        // v5.2 anti-deadlock: never block behind an
                        // in-flight refresh. The refresh may be
                        // riding THIS proxy (controlSocksPort points
                        // at our own chain once connected), so the
                        // worker dialling Guardian for it must get
                        // the current pass at once; if that pass is
                        // refused upstream, the refresh falls back
                        // to direct with strict timeouts.
                        FirefoxAuth.Pass cur = firefoxPass;
                        int decision = FirefoxAuth.passDecision(
                                firefoxPassRefreshing,
                                Thread.currentThread()
                                        == firefoxPassRefreshThread,
                                cur != null && !cur.token.isEmpty(),
                                cur == null || cur.expiresAtSec
                                        - System.currentTimeMillis() / 1000
                                        < 120);
                        if (decision == FirefoxAuth.PASS_USE_CURRENT
                                && firefoxPassRefreshing) {
                            return cur.token;
                        }
                        if (decision == FirefoxAuth.PASS_FAIL_FAST) {
                            throw new FirefoxAuth.StageException(
                                    "guardian", 0,
                                    I18n.t("مجوز فایرفاکس در حال تازه‌سازی است"));
                        }
                        // One refresh at a time: proxy threads race
                        // here on expiry/401, and parallel mint+fetch
                        // would overwrite firefoxPass/access token.
                        // Expiry is re-checked inside the lock.
                        synchronized (firefoxPassLock) {
                            checkCancelled(gen);
                            long now = System.currentTimeMillis() / 1000;
                            if (firefoxPass == null
                                    || firefoxPass.expiresAtSec - now < 120) {
                                firefoxPassRefreshing = true;
                                firefoxPassRefreshThread =
                                        Thread.currentThread();
                                try {
                                    firefoxAccessToken =
                                            FirefoxAuth.mintAccessToken(
                                                    firefoxSessionToken);
                                    firefoxPass = FirefoxAuth.fetchPass(
                                            firefoxAccessToken);
                                    firefoxQuota =
                                            FirefoxAuth.quotaText(firefoxPass);
                                    logEvent("[firefox:guardian] pass refreshed"
                                            + (FirefoxAuth.controlSocksPort > 0
                                               ? " via engine SOCKS"
                                               : " direct"));
                                } finally {
                                    firefoxPassRefreshing = false;
                                    firefoxPassRefreshThread = null;
                                }
                            }
                            return firefoxPass.token;
                        }
                    }
                    public void passRefused(String token) {
                        if (!isCurrent(gen)) return;
                        // A 401 during an in-flight refresh must not
                        // block on the refresh lock (same deadlock);
                        // the refresh replaces the pass anyway.
                        if (firefoxPassRefreshing) return;
                        synchronized (firefoxPassLock) {
                            // Only expire the pass that was refused;
                            // a late 401 for an old token must not
                            // kill a pass another thread just refreshed.
                            if (firefoxPass != null && token != null
                                    && token.equals(firefoxPass.token)) {
                                logEvent("[firefox:connect] pass refused (401), refreshing");
                                firefoxPass.expiresAtSec = 0;
                            }
                        }
                    }
                });
                int socks = firefoxProxy.start();
                // The Firefox proxy requires ChainAuth credentials;
                // NetUtil offers method 0x02 and answers with the
                // current ChainAuth pair when the server picks it.
                NetUtil.Trace t = NetUtil.probeTunnel("firefox", 0, socks, 12000);
                checkCancelled(gen);
                if (t == null) throw new FirefoxAuth.StageException("exit", 0,
                        srv.hostname + " · " + firefoxProxy.lastConnect);
                logEvent("[firefox:exit] OK " + t.ip + " " + t.loc
                        + " · " + firefoxProxy.lastConnect);
                if (!t.ip.isEmpty()) { exitIp = t.ip; exitLoc = t.loc; }
                pingMs = t.pingMs;
                endpoint = srv.key();
                if (keepPrev && !tunReplaced) {
                    // Exit verified: only now stop the previous
                    // engine's TUN/core (keeping the new Firefox
                    // proxy) and take over the TUN. Claim under
                    // stateLock, stop OUTSIDE it (native stopLoop /
                    // process wait must not block state transitions).
                    ClaimedCores claimed;
                    synchronized (stateLock) {
                        checkCancelled(gen);
                        claimed = claimCoresLocked(true);
                    }
                    stopClaimedCores(claimed);
                    synchronized (stateLock) {
                        checkCancelled(gen);
                        tunReplaced = true;
                    }
                    // Previous engine (and its old-credential SOCKS
                    // inbound) is gone: rotate credentials now, so
                    // the new Firefox proxy + chain config + inbound
                    // all use fresh ones. The proxy checks ChainAuth
                    // per connection, so it picks the new pair up
                    // without a restart.
                    ChainAuth.regenerate();
                }
                // tcpDns: the Firefox proxy rejects UDP, so Xray's
                // built-in DNS must run over TCP (tcp://1.1.1.1 …).
                // Credentials: Xray's SOCKS outbound must authenticate
                // to the Firefox proxy with the ChainAuth pair.
                String config = ConfigBuilder.buildSocksChainConfig(
                        socks, true, ChainAuth.user(), ChainAuth.pass());
                tunAttempted = true;
                startTun(gen, config, labelOf("firefox"));
                engineLabel = labelOf("firefox");
                connectedName = NetUtil.countryFa(exitLoc.isEmpty()
                        ? srv.country : exitLoc) + " · " + srv.hostname;
                markVerified(gen);
                // Pass refresh can now ride our own SOCKS chain.
                FirefoxAuth.controlSocksPort = ConfigBuilder.SOCKS_PORT;
                getSharedPreferences("hamid_xray", MODE_PRIVATE).edit()
                        .putString("firefox_server_" + netKey, srv.key()).apply();
                logEvent(I18n.t("فایرفاکس وصل شد: ") + srv.hostname
                        + " (" + srv.country + ")");
                return;
            } catch (CancelledException cancelled) {
                stopFirefoxProxyOnly();
                throw cancelled;
            } catch (Exception e) {
                checkCancelled(gen);
                failure = e;
                logEvent("[firefox:connect] " + srv.hostname + " failed: "
                        + e.getMessage()
                        + (firefoxProxy == null || firefoxProxy.lastConnect.isEmpty()
                           ? "" : " · " + firefoxProxy.lastConnect));
                stopFirefoxProxyOnly();
                // Only clean a partial TUN we started; never stop the
                // previous engine's cores before replacement.
                if (tunAttempted) stopTunOnly(gen);
            }
        }
        throw failure != null ? failure
                : new FirefoxAuth.StageException("connect", 0,
                        I18n.t("هیچ سرور فایرفاکسی پاسخ نداد"));
    }

    /**
     * Registration-assigned endpoint from the identity file
     * (assigned_endpoint, host only in the core's TOML), as a
     * --peer target, or null. Scanned line-by-line; the file also
     * holds device keys, so nothing from it is ever logged.
     */
    private String assignedEndpoint(String mode) {
        File identity = new File(aetherDir(), ScanPlan.identityFile(mode));
        if (!identity.exists()) return null;
        try (BufferedReader r = new BufferedReader(
                new java.io.FileReader(identity))) {
            String line;
            while ((line = r.readLine()) != null) {
                String peer = WarpFast.parseAssignedLine(line);
                if (peer != null) return peer;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Run one engine's stages; returns null on success, else failure. */
    private Exception runStages(long gen, String mode, List<String> modeFlags,
                                List<ScanPlan.Stage> stages, String region,
                                int aetherSocks, int aetherHttp,
                                int probeHttpPort, int socksPort,
                                long timeoutCapMs, long deadlineAtMs,
                                String netKey)
            throws Exception {
        scanStageTotal = stages.size();
        Exception stageFailure = null;
        for (int i = 0; i < stages.size(); i++) {
            checkCancelled(gen);
            ScanPlan.Stage stage = stages.get(i);
            scanStageIndex = i + 1;
            scanStageLabel = stage.labelFa;
            scanStartedAt = System.currentTimeMillis();
            endpointsSeen = 0;
            setStatus(gen, I18n.t("مرحله‌ی ") + (i + 1) + I18n.t(" از ") + stages.size() + " — "
                    + stage.labelFa);
            logEvent(labelOf(mode) + I18n.t(" — مرحله‌ی ") + (i + 1) + "/" + stages.size()
                    + ": " + stage.labelFa
                    + (region != null && !region.isEmpty()
                       ? I18n.t(" (کشور سایفون: ") + ScanPlan.regionLabelFa(region) + ")"
                       : ""));
            long timeout = timeoutCapMs > 0
                    ? Math.min(stage.timeoutMs, timeoutCapMs) : stage.timeoutMs;
            // Global auto deadline: a stage never gets more than
            // the budget left, and a stage that cannot plausibly
            // finish is not started at all.
            long left = remainingMs(deadlineAtMs);
            if (left <= 3000) {
                logEvent(deadlineExceededText()
                        + " (stage " + (i + 1) + "/" + stages.size()
                        + " not started)");
                return new Exception(deadlineExceededText());
            }
            if (timeout > left) {
                timeout = left;
                logEvent((I18n.EN
                        ? "Stage capped by auto budget: "
                        : "مرحله با بودجه‌ی اتصال هوشمند محدود شد: ")
                        + (timeout / 1000) + "s");
            }
            try {
                stageVerifiedAtMs = 0;
                startAether(gen, mode, modeFlags, stage, region,
                        aetherSocks, aetherHttp);
                waitForTunnel(gen, mode, probeHttpPort, socksPort, timeout);
                // Verified win (independent exit probe, or the
                // core's own end-to-end data-plane validation):
                // warm-cache it ranked by time-to-verified, and
                // record the transport for H2-backoff/order.
                long now = System.currentTimeMillis();
                long ttfe = stageVerifiedAtMs > 0
                        ? stageVerifiedAtMs - connectStartedAtMs
                        : now - connectStartedAtMs;
                String transport = !stage.transport.isEmpty()
                        ? stage.transport
                        : "warp".equals(mode) ? "wg"
                        : stage.extraArgs.contains("--h2") ? "h2" : "h3";
                String winPeer = !stage.peer.isEmpty() ? stage.peer : endpoint;
                logEvent("TTFE stage engine=" + mode + " net=" + netKey
                        + " stage=" + (i + 1) + "/" + stages.size()
                        + " transport=" + transport
                        + " peer=" + winPeer + " ms=" + ttfe
                        + " verified=" + exitVerified);
                if (exitVerified || coreValidated) {
                    WarpFast.saveVerified(this, netKey, winPeer,
                            stage.sniArg(), transport, ttfe, now);
                    WarpFast.recordWin(this, netKey, transport, now);
                }
                return null;
            } catch (CancelledException cancelled) {
                stopAetherOnly();
                throw cancelled;
            } catch (Exception e) {
                stageFailure = e;
                Log.w(TAG, "stage " + (i + 1) + " of " + mode + " failed: "
                        + e.getMessage());
                stopAetherOnly();
                checkCancelled(gen);
                if (i + 1 < stages.size()) {
                    setStatus(gen, I18n.t("این مرحله جواب نداد؛ تلاش با روش بعدی…"));
                }
            }
        }
        return stageFailure;
    }

    /** Wait until the Aether tunnel really carries traffic. */
    private void waitForTunnel(long gen, String mode, int httpPort, int socksPort,
                               long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        long validatedAt = 0;
        boolean probedAfterValidation = false;
        while (System.currentTimeMillis() < deadline) {
            checkCancelled(gen);
            if (!aetherAlive()) {
                throw new Exception(I18n.t("هسته‌ی Aether متوقف شد (کد خروج ")
                        + coreExitCode + "): " + lastLogLine);
            }
            if (zeroCandidateScan && !coreValidated && !socksReady) {
                throw new Exception(I18n.t("اسکن بدون هیچ endpoint سالمی تمام شد"));
            }
            boolean validated = coreValidated;
            if (validated && validatedAt == 0) {
                validatedAt = System.currentTimeMillis();
                logEvent(I18n.t("هسته عبور واقعی ترافیک را تأیید کرد؛ بررسی خروجی…"));
            }
            // v2.8: only probe once the core says the data plane is up
            // (or its SOCKS listener is open). Probing earlier just
            // burned up to 3x6 s of sequential timeouts per loop, and
            // the generate_204 fallbacks are skipped once the core has
            // validated end-to-end. TUN no longer waits on a slow
            // trace: one probe attempt + a 6 s grace after core
            // validation is enough (exit IP refreshes in background).
            if (validated || socksReady) {
                // Cap each probe by the stage time left so one slow
                // probe cannot overshoot the stage/auto deadline by
                // its full timeout. No credentials here: this probes
                // the Aether/Psiphon core's own HTTP/SOCKS proxy,
                // which has no ChainAuth.
                int probeMs = (int) Math.max(500,
                        Math.min(4000, deadline - System.currentTimeMillis()));
                NetUtil.Trace t = NetUtil.probeTunnel(mode, httpPort, socksPort,
                        probeMs, !validated);
                if (validated) probedAfterValidation = true;
                if (t != null && !"warp-off".equals(t.verification)) {
                    if (!t.ip.isEmpty()) { exitIp = t.ip; exitLoc = t.loc; }
                    pingMs = t.pingMs;
                    logEvent(I18n.t("خروجی تأیید شد (") + t.verification + ")"
                            + (t.ip.isEmpty() ? "" : " IP=" + t.ip + " " + t.loc));
                    stageVerifiedAtMs = System.currentTimeMillis();
                    markVerified(gen);
                    return;
                }
                if (t != null) {
                    // warp=off on a WARP mode: traffic is leaking direct.
                    logEvent(I18n.t("خروجی warp=off بود؛ این مسیر رد شد"));
                    throw new Exception(I18n.t("خروجی این مسیر از WARP رد نشد (warp=off)"));
                }
                if (validatedAt > 0 && probedAfterValidation
                        && System.currentTimeMillis() - validatedAt > 6000) {
                    // Core validated end-to-end but the independent
                    // exit probe stayed silent: tunnel stays up
                    // UNVERIFIED (not saved, not shown protected);
                    // the watchdog keeps probing and promotes it.
                    logEvent(I18n.t("بررسی مستقل خروجی پاسخ نداد؛ خروجی تأییدنشده می‌ماند"));
                    // Core data-plane validation still counts for
                    // warm ranking (never for the green status).
                    stageVerifiedAtMs = validatedAt;
                    pingMs = -1;
                    markUnverified(gen);
                    return;
                }
            }
            Thread.sleep(Math.min(validated || socksReady ? 700 : 1200,
                    Math.max(50, deadline - System.currentTimeMillis())));
        }
        throw new Exception(("psiphon".equals(mode)
                ? I18n.t("تونل سایفون در این مرحله برقرار نشد (")
                : I18n.t("در این مرحله endpoint سالمی پیدا نشد ("))
                + (timeoutMs / 1000) + I18n.t(" ثانیه اسکن شد)"));
    }

    /**
     * A free loopback port, distinct from every port already in
     * used (which the caller keeps for the whole mode attempt).
     * Retries the bind: a single failed/duplicate draw previously
     * fell back to a fixed port that another app — or our own
     * second draw — could already hold, and the core then died on
     * bind with a misleading scan failure. Binds 127.0.0.1
     * explicitly, matching how the cores bind.
     */
    private static int freePort(Set<Integer> used) throws Exception {
        for (int attempt = 0; attempt < 16; attempt++) {
            try (java.net.ServerSocket ss = new java.net.ServerSocket()) {
                ss.setReuseAddress(false);
                ss.bind(new java.net.InetSocketAddress("127.0.0.1", 0));
                int port = ss.getLocalPort();
                if (port > 0 && used.add(port)) return port;
            } catch (Exception ignored) {
                // retry with a fresh draw
            }
        }
        throw new Exception(I18n.EN
                ? "No free local port for the core"
                : "پورت محلی آزادی برای هسته پیدا نشد");
    }

    /**
     * Register the WARP identity (key generation + device enrollment) as a
     * separate step with TLS fragmentation, retrying once. Skipped when an
     * identity from a previous version/run already exists, so the user's
     * saved key is preserved.
     */
    private void ensureIdentity(long gen, String mode, long deadlineAtMs)
            throws Exception {
        // One registration at a time, ever: parallel preparation
        // (v4.6) must not race a second core writing identity.
        synchronized (registerLock) {
            ensureIdentityLocked(gen, mode, deadlineAtMs);
        }
    }

    private void ensureIdentityLocked(long gen, String mode, long deadlineAtMs)
            throws Exception {
        File identity = new File(aetherDir(), ScanPlan.identityFile(mode));
        if (identity.exists() && identity.length() > 0) return;
        scanStageLabel = I18n.t("ساخت کلید و ثبت دستگاه WARP");
        setStatus(gen, I18n.t("ساخت کلید و ثبت دستگاه WARP…"));
        // Both attempts dial a known Cloudflare API address
        // directly with the real SNI/Host (v4.6; verified flags
        // --api-address/--api-sni/--api-host in cli.rs, address
        // 162.159.137.105 in its own help text): attempt 1 used
        // to burn ~90 s on filtered/poisoned DNS first. Attempt 2
        // uses the sibling address. Cloudflare refuses a call
        // whose SNI and Host differ (account.rs), so both stay
        // api.devices.cloudflare.com.
        // warp-psiphon: registration itself goes out through Psiphon.
        for (int attempt = 1; attempt <= 2; attempt++) {
            checkCancelled(gen);
            try {
                List<String> cmd = aetherCommand();
                cmd.add("--register");
                cmd.add(ScanPlan.registerTarget(mode));
                cmd.add("--fragment");
                cmd.add("--native-lib-dir");
                cmd.add(getApplicationInfo().nativeLibraryDir);
                cmd.add("--psiphon-dir");
                cmd.add(new File(aetherDir(), "psiphon").getAbsolutePath());
                if ("warp-psiphon".equals(mode)) {
                    cmd.add("--psiphon-reverse");
                    File overlay = writePsiphonOverlay(mode);
                    if (overlay != null) {
                        cmd.add("--psiphon-config");
                        cmd.add(overlay.getAbsolutePath());
                    }
                    cmd.add("--psiphon-cdn-sets");
                    cmd.add(PsiphonConfig.CDN_SETS);
                } else {
                    cmd.add("--api-address");
                    cmd.add(attempt == 1 ? "162.159.137.105"
                                         : "162.159.138.105");
                    cmd.add("--api-sni");
                    cmd.add("api.devices.cloudflare.com");
                    cmd.add("--api-host");
                    cmd.add("api.devices.cloudflare.com");
                }
                logEvent(I18n.t("ثبت کلید WARP، تلاش ") + attempt
                        + ("warp-psiphon".equals(mode) ? I18n.t(" از مسیر سایفون")
                           : I18n.t(" با آدرس مستقیم API")));
                cmd.add("--config");
                cmd.add(new File(aetherDir(), "aether.toml").getAbsolutePath());
                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.directory(aetherDir());
                pb.redirectErrorStream(true);
                pb.environment().put("HOME", aetherDir().getAbsolutePath());
                pb.environment().put("TMPDIR", getCacheDir().getAbsolutePath());
                java.lang.Process proc = pb.start();
                synchronized (stateLock) {
                    // Cancel may have landed while pb.start() ran:
                    // never register a process for a stale generation.
                    if (!isCurrent(gen)) {
                        proc.destroy();
                        throw new CancelledException();
                    }
                    registerProcess = proc;
                }
                Thread pump = new Thread(() -> pumpLog(proc, gen, false), "aether-register-log");
                pump.start();
                try {
                    // Registration waits are capped by the auto
                    // deadline too: 90/240 s here alone could blow
                    // the whole 120 s ladder budget.
                    long waitSec = "warp-psiphon".equals(mode) ? 240 : 90;
                    long leftMs = remainingMs(deadlineAtMs);
                    if (leftMs != Long.MAX_VALUE) {
                        waitSec = Math.max(1,
                                Math.min(waitSec, leftMs / 1000));
                    }
                    boolean done = Compat.waitFor(proc, waitSec,
                            TimeUnit.SECONDS);
                    if (!done) {
                        proc.destroy(); // destroyForcibly is API 26
                        Log.w(TAG, "identity registration timed out, attempt " + attempt);
                    } else if (proc.exitValue() == 0
                            || (identity.exists() && identity.length() > 0)) {
                        Log.i(TAG, "WARP identity ready for " + mode);
                        logEvent(I18n.t("کلید WARP آماده شد (") + labelOf(mode) + ")");
                        return;
                    } else {
                        Log.w(TAG, "identity registration exit " + proc.exitValue()
                                + ", attempt " + attempt);
                    }
                } finally {
                    // The registration process must never outlive the
                    // attempt: on cancel the worker interrupt lands in
                    // Compat.waitFor, and this destroy kills the core
                    // instead of leaving it registering as an orphan.
                    // (Destroying an already-exited process is a no-op.
                    // the stop path's claim also destroys registerProcess,
                    // for promptness.)
                    proc.destroy();
                    synchronized (stateLock) {
                        if (registerProcess == proc) registerProcess = null;
                    }
                }
            } catch (CancelledException cancelled) {
                throw cancelled;
            } catch (Exception e) {
                Log.w(TAG, "identity registration error: " + e.getMessage());
            }
            checkCancelled(gen);
        }
        // Not fatal here: the tunnel stages retry provisioning inside the
        // core and their failure message explains the registration problem.
        Log.w(TAG, "identity pre-registration did not confirm; continuing to scan");
    }

    private List<String> aetherCommand() throws Exception {
        String nativeDir = getApplicationInfo().nativeLibraryDir;
        File bin = new File(nativeDir, "libaether.so");
        if (!bin.exists()) throw new Exception(I18n.t("هسته‌ی Aether در اپ پیدا نشد"));
        if (!bin.canExecute()) {
            // extractNativeLibs=true normally keeps the exec bit; restore it
            // defensively so a stripped bit never masquerades as "no endpoint".
            bin.setExecutable(true, false);
        }
        List<String> cmd = new ArrayList<>();
        cmd.add(bin.getAbsolutePath());
        return cmd;
    }

    /** Read exit IP/country/ping through the local SOCKS inbound. */
    private boolean verifyExit(long gen, int socksPort, int waitMs)
            throws CancelledException {
        long deadline = System.currentTimeMillis() + waitMs;
        while (System.currentTimeMillis() < deadline) {
            checkCancelled(gen);
            try {
                int probeMs = (int) Math.max(500, Math.min(7000,
                        deadline - System.currentTimeMillis()));
                NetUtil.Trace t = NetUtil.probeTunnel("xray", 0, socksPort,
                        probeMs);
                if (t != null && !"warp-off".equals(t.verification)) {
                    if (!t.ip.isEmpty()) { exitIp = t.ip; exitLoc = t.loc; }
                    pingMs = t.pingMs;
                    markVerified(gen);
                    return true;
                }
                Thread.sleep(700);
            } catch (InterruptedException e) {
                throw new CancelledException();
            } catch (Exception e) {
                try {
                    Thread.sleep(700);
                } catch (InterruptedException ie) {
                    throw new CancelledException();
                }
            }
        }
        // Tunnel is up but the exit check did not answer: caller
        // keeps it unverified (manual) or moves on (auto).
        Log.w(TAG, "exit verify did not answer");
        checkCancelled(gen);
        return false;
    }

    /**
     * Watchdog: refresh exit IP/country, and keep verification
     * honest. Repeated exit-check failures move the tunnel to
     * checking/unverified (status + notification, last verified
     * time shown) instead of stale green; only a confirmed outage
     * (local SOCKS dead, core dead, or warp=off leak) records a
     * cut-short against engine ranking — a silent trace endpoint
     * alone never demotes an engine.
     */
    private void exitRefreshLoop(long gen) {
        int failures = 0;
        while (gen == generation && running && !stopRequested) {
            boolean warpOff = false;
            try {
                NetUtil.Trace t;
                try {
                    t = NetUtil.trace(ConfigBuilder.SOCKS_PORT, 8000);
                } catch (Exception traceFailed) {
                    // Trace host blocked/silent is not proof the
                    // tunnel is down: fall back to probeTunnel,
                    // whose generate_204 checks prove real HTTPS
                    // through the SOCKS chain. A warp=off answer
                    // still rejects below (leak, not a block).
                    if (gen != generation || !running) return;
                    t = NetUtil.probeTunnel(engineKey, 0,
                            ConfigBuilder.SOCKS_PORT, 4000, true);
                    if (t == null) throw traceFailed;
                    if ("warp-off".equals(t.verification)) {
                        warpOff = true;
                        throw new Exception("warp-off");
                    }
                }
                if (gen != generation || !running) return;
                if (!t.ip.isEmpty() && !NetUtil.traceAccepted(engineKey, t)) {
                    warpOff = true;
                    throw new Exception("warp-off");
                }
                boolean wasVerified = exitVerified;
                // generate_204 carries no IP/loc: keep the last
                // known exit instead of blanking it.
                if (!t.ip.isEmpty()) exitIp = t.ip;
                if (!t.loc.isEmpty()) exitLoc = t.loc;
                pingMs = t.pingMs;
                if (!exitLoc.isEmpty()) {
                    connectedName = NetUtil.countryFa(exitLoc)
                            + (endpoint.isEmpty() ? "" : " · " + endpoint);
                }
                failures = 0;
                markVerified(gen); // promotes + saves last-ok if pending
                if (!wasVerified) {
                    logEvent(I18n.t("خروجی تأیید شد؛ اتصال محافظت‌شده است"));
                    synchronized (stateLock) {
                        if (gen == generation && running) {
                            setStatus(I18n.t("محافظت شده"));
                            startForegroundNotification(
                                    engineLabel + " · " + connectedName);
                        }
                    }
                }
            } catch (Exception ignored) {
                if (gen != generation || !running) return;
                failures++;
                exitChecking = true;
                if (failures >= 2) {
                    boolean wasVerified = exitVerified;
                    exitVerified = false;
                    synchronized (stateLock) {
                        if (gen == generation && running) {
                            setStatus(unverifiedStatusText());
                            startForegroundNotification(unverifiedStatusText()
                                    + " · " + engineLabel);
                        }
                    }
                    if (wasVerified || failures == 2) {
                        logEvent(I18n.t("بررسی خروجی پاسخ نمی‌دهد؛ وضعیت تأییدنشده شد")
                                + (lastVerifiedAt > 0
                                        ? I18n.t(" · آخرین تأیید ")
                                          + new java.text.SimpleDateFormat(
                                                "HH:mm:ss", java.util.Locale.US)
                                                .format(new java.util.Date(
                                                        lastVerifiedAt))
                                        : ""));
                    }
                    boolean confirmed = warpOff
                            || !socksListening(ConfigBuilder.SOCKS_PORT)
                            || (aetherProcess != null && !aetherAlive());
                    long age = System.currentTimeMillis() - connectedSince;
                    if (confirmed && age < 60000 && !cutRecorded) {
                        // Tunnel up then killed by filter, confirmed
                        // by a dead core/SOCKS or a leak: record once
                        // so auto demotes this engine on this network.
                        cutRecorded = true;
                        logEvent(I18n.t("تونل زود قطع شد (احتمال فیلتر SNI)؛ ثبت شد"));
                        String net = Store.networkKey(this);
                        android.content.SharedPreferences prefs =
                                getSharedPreferences("hamid_xray", MODE_PRIVATE);
                        int cuts = prefs.getInt(
                                "cut_" + net + "_" + engineKey, 0) + 1;
                        prefs.edit().putInt(
                                "cut_" + net + "_" + engineKey, cuts).apply();
                    }
                }
            }
            try {
                // v4.9: failure backoff 10/20/40/60s (battery);
                // success cadence unchanged at 30s.
                Thread.sleep(ScanPlan.watchdogSleepMs(failures));
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private File aetherDir() {
        File dir = new File(getFilesDir(), "aether");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private void wipeWarpIdentity() {
        File[] files = aetherDir().listFiles();
        if (files != null) {
            for (File f : files) {
                // Identity/config files only; the core recreates them.
                if (f.isFile()) f.delete();
            }
        }
        Log.i(TAG, "WARP identity wiped; a fresh key will be registered");
    }

    /** v3.0 Psiphon speed overlay file (signature key so discovered
     *  servers persist + fronted-meek-first initial phase).
     *  v4.9: carries the user's protocol preference + Beast Mode
     *  workers; the file is only rewritten when its content
     *  actually changes (connect-path IO cache). */
    private String lastOverlayJson = "";

    private File writePsiphonOverlay(String mode) {
        try {
            String json = PsiphonConfig.overlayJson(
                    mode, psiphonProtocol, psiphonWorkers);
            if (PsiphonConfig.fellBack(psiphonProtocol, mode)) {
                logEvent(I18n.EN
                        ? "Psiphon QUIC protocols cannot run inside "
                                + "WARP (TCP only); using fronted "
                                + "meek for this stage"
                        : "پروتکل‌های QUIC سایفون داخل وارپ اجرا "
                                + "نمی‌شوند (فقط TCP)؛ در این مرحله "
                                + "meek فرانت‌شده استفاده می‌شود");
            } else if (!"auto".equals(psiphonProtocol)
                    || psiphonWorkers > 0) {
                logEvent("Psiphon protocol="
                        + psiphonProtocol
                        + " workers=" + (psiphonWorkers > 0
                                ? psiphonWorkers : "auto"));
            }
            File overlay = new File(aetherDir(), "psiphon-overlay.json");
            if (!json.equals(lastOverlayJson) || !overlay.exists()) {
                java.io.FileWriter w = new java.io.FileWriter(overlay);
                w.write(json);
                w.close();
                lastOverlayJson = json;
            }
            return overlay;
        } catch (Exception e) {
            Log.w(TAG, "psiphon overlay write failed", e);
            return null;
        }
    }

    private void startAether(long gen, String mode, List<String> modeFlags,
                             ScanPlan.Stage stage, String psiphonRegion,
                             int socksPort, int httpPort) throws Exception {
        List<String> stageArgs = stage.extraArgs;
        checkCancelled(gen);
        coreValidated = false;
        innerValidated = false;
        socksReady = false;
        zeroCandidateScan = false;
        coreExitCode = Integer.MIN_VALUE;
        List<String> cmd = aetherCommand();
        cmd.addAll(modeFlags);
        // No forced -4: the core defaults to IPv4 and stages can add
        // --dual; LML-VPN runs dual-stack.
        cmd.add("--bind");
        cmd.add("127.0.0.1:" + socksPort);
        if (!"psiphon".equals(mode) && !"psiphon-warp".equals(mode)) {
            cmd.add("--http-proxy");
            cmd.add("127.0.0.1:" + httpPort);
        }
        // v4.6 per-stage core budgets (flags verified in the
        // bundled cli.rs; defaults 30/10/2): peer stages 10/6,
        // scan stages 20/10, replacing the global 45/12 that
        // taxed every failed stage. --reconnect-secs 2 lets the
        // core re-verify its previous gateway itself after a
        // drop instead of a full app re-ladder.
        cmd.add("--startup-secs");
        cmd.add(String.valueOf(stage.startupSecs));
        cmd.add("--validate-secs");
        cmd.add(String.valueOf(stage.validateSecs));
        cmd.add("--reconnect-secs");
        cmd.add("2");
        cmd.add("--config");
        cmd.add(new File(aetherDir(), "aether.toml").getAbsolutePath());
        // Where the bundled psiphon-tunnel-core (libpsiphon.so) lives, and
        // where Psiphon keeps its data (preserved across upgrades/new key).
        cmd.add("--native-lib-dir");
        cmd.add(getApplicationInfo().nativeLibraryDir);
        cmd.add("--psiphon-dir");
        cmd.add(new File(aetherDir(), "psiphon").getAbsolutePath());
        if (psiphonRegion != null && !psiphonRegion.isEmpty()
                && ScanPlan.usesPsiphonRegion(mode)) {
            cmd.add("--psiphon-region");
            cmd.add(psiphonRegion);
        }
        if (PsiphonConfig.usesPsiphon(mode)) {
            File overlay = writePsiphonOverlay(mode);
            if (overlay != null) {
                cmd.add("--psiphon-config");
                cmd.add(overlay.getAbsolutePath());
            }
        }
        cmd.addAll(stageArgs);
        logEvent(I18n.t("اجرای هسته: ") + Compat.join(" ", cmd.subList(1, cmd.size())));
        cmd.add("--stats");
        cmd.add("--stats-secs");
        cmd.add("30");
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(aetherDir());
        pb.redirectErrorStream(true);
        pb.environment().put("HOME", aetherDir().getAbsolutePath());
        pb.environment().put("TMPDIR", getCacheDir().getAbsolutePath());
        checkCancelled(gen);
        // Start outside stateLock; install under it. A cancel/stop
        // that landed during pb.start() claimed aetherProcess
        // (still null/old), so the generation check here is what
        // prevents resurrecting a core after stopAll ran: a stale
        // process is destroyed instead of installed.
        java.lang.Process started = pb.start();
        synchronized (stateLock) {
            if (!isCurrent(gen)) {
                started.destroy();
                throw new CancelledException();
            }
            aetherProcess = started;
        }
        final java.lang.Process proc = started;
        new Thread(() -> pumpLog(proc, gen, true), "aether-log").start();
        Log.i(TAG, "aether started: " + cmd);
    }

    private void stopAetherOnly() {
        // Claim the process under stateLock, but destroy/wait OUTSIDE
        // it: holding the lock for up to 5 s blocked start/stop state
        // transitions (and anything reading state) behind a dying
        // core. The caller still waits, so stage sequencing (same
        // ports reused by the next stage) is unchanged; a newer
        // stage's process is a different object and is never touched.
        java.lang.Process proc;
        synchronized (stateLock) {
            proc = aetherProcess;
            aetherProcess = null;
        }
        if (proc == null) return;
        try {
            proc.destroy();
            if (!Compat.waitFor(proc, 3, TimeUnit.SECONDS)) {
                proc.destroy(); // destroyForcibly is API 26
                Compat.waitFor(proc, 2, TimeUnit.SECONDS);
            }
        } catch (Exception ignored) {
        }
    }

    private void pumpLog(java.lang.Process proc, long gen, boolean trackState) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                proc.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (gen != generation) continue; // stale core: discard
                lastLogLine = ScanPlan.maskLog(line);
                logEvent(line);
                Log.i(TAG, "aether: " + line);
                synchronized (logLines) {
                    logLines.addLast(line);
                    while (logLines.size() > 14) logLines.removeFirst();
                    StringBuilder sb = new StringBuilder();
                    for (String l : logLines) sb.append(l).append('\n');
                    logTail = sb.toString();
                }
                if (!trackState) continue; // registration log: no state
                String lower = line.toLowerCase();
                if (lower.contains("tunnel validated (end-to-end")
                        || lower.contains("psiphon is ready")) coreValidated = true;
                if (lower.contains("[inner]") && lower.contains("validated")) {
                    innerValidated = true;
                    coreValidated = true;
                }
                if (lower.contains("socks5 server listening")) socksReady = true;
                if (ScanPlan.isZeroCandidateScan(line)) zeroCandidateScan = true;
                // Remembered endpoint must be the gateway actually
                // used (v2.8 --peer stage), not a scan candidate.
                if (lower.contains("using cloudflare edge")
                        || lower.contains("using forced peer")
                        || (lower.contains("cached gateway")
                            && lower.contains("still works"))) {
                    Matcher m = IP_PORT.matcher(line);
                    if (m.find()) {
                        endpoint = m.group(1);
                        endpointsSeen++;
                    }
                } else if (lower.contains("candidate ok")) {
                    endpointsSeen++;
                }
                if (connecting && gen == generation) {
                    String progress = ScanPlan.progressFa(line);
                    if (progress != null) {
                        setStatus(gen, progress + (scanStageTotal > 0
                                ? I18n.t(" (مرحله‌ی ") + scanStageIndex + I18n.t(" از ")
                                + scanStageTotal + ")" : ""));
                    }
                    // No broadcast: UI polls the static fields.
                }
            }
        } catch (Exception ignored) {
        }
        try {
            int code = proc.exitValue();
            if (trackState && gen == generation) {
                coreExitCode = code;
                logEvent(I18n.t("هسته‌ی Aether با کد ") + code + I18n.t(" متوقف شد"));
            }
        } catch (Exception ignored) {
        }
    }

    private boolean aetherAlive() {
        if (aetherProcess == null) return false;
        try {
            aetherProcess.exitValue();
            return false;
        } catch (IllegalThreadStateException e) {
            return true;
        }
    }

    private void startTun(long gen, String config, String sessionName)
            throws Exception {
        // establish() + native startLoop run OUTSIDE stateLock
        // (they can block), serialized against every stop/start by
        // lifecycleLock so a new loop never races the previous
        // stopLoop on the same loopback ports. Generation is
        // checked before, and again when installing the fields: a
        // cancel that landed mid-start tears the just-started
        // loop/TUN down instead of resurrecting them.
        synchronized (lifecycleLock) {
            checkCancelled(gen);
            Builder builder = new Builder();
            builder.setSession(sessionName.isEmpty() ? "Hex Pro VPN" : sessionName);
            builder.setMtu(ConfigBuilder.MTU);
            builder.addAddress("172.19.0.1", 30);
            builder.addRoute("0.0.0.0", 0);
            try {
                builder.addAddress("fdfe:dcba:9876::1", 126);
                builder.addRoute("::", 0);
            } catch (Exception ignored) {
            }
            builder.addDnsServer("1.1.1.1");
            builder.addDnsServer("8.8.8.8");
            builder.setBlocking(false);
            try {
                builder.addDisallowedApplication(getPackageName());
            } catch (Exception ignored) {
            }
            ParcelFileDescriptor tun = builder.establish();
            if (tun == null) {
                throw new Exception(I18n.t("ساخت رابط VPN انجام نشد"));
            }
            // getFd(), NOT detachFd(), and keep the ParcelFileDescriptor:
            // detachFd() + tunInterface=null left nothing able to close
            // the TUN, so stop paths' tunInterface.close() was dead code
            // and the interface relied entirely on the core closing the
            // fd it was handed. The fd number is lent to Xray for the
            // loop's lifetime (the v2rayNG pattern); stop paths always
            // controller.stopLoop() first, then tunInterface.close(),
            // so the PFD remains the owner that tears the TUN down.
            // No extra dup() here: a dup handed to the core would keep
            // the TUN device alive after our close if the core did not
            // close its copy.
            CoreController ctrl = Libv2ray.newCoreController(this);
            try {
                ctrl.startLoop(config, tun.getFd());
            } catch (Throwable t) {
                try { tun.close(); } catch (Exception ignored) {}
                if (t instanceof Exception) throw (Exception) t;
                throw new Exception(t);
            }
            boolean install;
            synchronized (stateLock) {
                install = isCurrent(gen);
                if (install) {
                    tunInterface = tun;
                    controller = ctrl;
                    activeController = ctrl;
                    resetTrafficStats();
                }
            }
            if (!install) {
                // Cancelled while starting: tear down (outside
                // stateLock), install nothing.
                try { ctrl.stopLoop(); } catch (Throwable ignored) {}
                try { tun.close(); } catch (Exception ignored) {}
                throw new CancelledException();
            }
        }
    }

    /** Fields claimed under stateLock for stopping outside it. */
    private static final class ClaimedCores {
        java.lang.Process register;
        FirefoxProxy firefox;
        CoreController controller;
        ParcelFileDescriptor tun;
        java.lang.Process aether;
        boolean resetControlSocks;
    }

    /** Caller holds stateLock. Atomically detach the core fields
     *  so no other path can stop (or read) the same objects, and a
     *  newer generation installing fresh fields is never touched.
     *  keepFirefoxProxy preserves the new Firefox proxy while the
     *  previous engine is torn down. */
    private ClaimedCores claimCoresLocked(boolean keepFirefoxProxy) {
        ClaimedCores claimed = new ClaimedCores();
        claimed.register = registerProcess;
        registerProcess = null;
        if (!keepFirefoxProxy) {
            claimed.firefox = firefoxProxy;
            firefoxProxy = null;
            claimed.resetControlSocks = true;
        }
        claimed.controller = controller;
        controller = null;
        if (activeController == claimed.controller) activeController = null;
        claimed.tun = tunInterface;
        tunInterface = null;
        claimed.aether = aetherProcess;
        aetherProcess = null;
        return claimed;
    }

    /** Stop claimed cores OUTSIDE stateLock, serialized against
     *  startTun/other stops by lifecycleLock. Native stopLoop and
     *  the Aether destroy+wait (up to ~5 s) therefore never block
     *  state transitions, while port reuse stays race-free. */
    private void stopClaimedCores(ClaimedCores claimed) {
        if (claimed == null) return;
        synchronized (lifecycleLock) {
            if (claimed.register != null) {
                // Kill an in-flight WARP registration on cancel/stop.
                // Destroy only; ensureIdentity's finally clears its
                // field identity-checked (already nulled by claim).
                try { claimed.register.destroy(); } catch (Exception ignored) {}
            }
            if (claimed.firefox != null) {
                try { claimed.firefox.stop(); } catch (Exception ignored) {}
            }
            if (claimed.controller != null) {
                try {
                    claimed.controller.stopLoop();
                } catch (Throwable ignored) {
                }
            }
            if (claimed.tun != null) {
                try {
                    claimed.tun.close();
                } catch (Exception ignored) {
                }
            }
            if (claimed.aether != null) {
                try {
                    claimed.aether.destroy();
                    if (!Compat.waitFor(claimed.aether, 3, TimeUnit.SECONDS)) {
                        claimed.aether.destroy(); // destroyForcibly is API 26
                        Compat.waitFor(claimed.aether, 2, TimeUnit.SECONDS);
                    }
                } catch (Exception ignored) {
                }
            }
            if (claimed.resetControlSocks) FirefoxAuth.controlSocksPort = 0;
        }
    }

    /** Stop cores only if gen is still current (stale cleanup must
     *  never kill a newer generation's cores). */
    private void stopCoresOnly(long gen) {
        ClaimedCores claimed;
        synchronized (stateLock) {
            if (gen != generation) return;
            claimed = claimCoresLocked(false);
        }
        stopClaimedCores(claimed);
    }

    private void stopFirefoxProxyOnly() {
        FirefoxProxy proxy;
        synchronized (stateLock) {
            proxy = firefoxProxy;
            firefoxProxy = null;
        }
        if (proxy != null) {
            try { proxy.stop(); } catch (Exception ignored) {}
        }
    }

    /** Clean a partial TUN/controller we started (Firefox retry). */
    private void stopTunOnly(long gen) {
        ClaimedCores claimed = new ClaimedCores();
        synchronized (stateLock) {
            if (gen != generation) return;
            claimed.controller = controller;
            controller = null;
            if (activeController == claimed.controller) {
                activeController = null;
            }
            claimed.tun = tunInterface;
            tunInterface = null;
        }
        stopClaimedCores(claimed);
    }

    /** v4.9: record a finished session into connection history
     *  (engine/country/duration/traffic/ping — never the exit IP).
     *  Called before the session fields are cleared. */
    private void recordHistoryLocked() {
        if (!running || connectedSince <= 0) return;
        long dur = (System.currentTimeMillis() - connectedSince) / 1000;
        if (dur < 3) return; // accidental taps are not history
        try {
            android.content.SharedPreferences prefs =
                    getSharedPreferences("hamid_vpn_pro", MODE_PRIVATE);
            String raw = prefs.getString("conn_history", "");
            prefs.edit().putString("conn_history",
                    ConnHistory.prepend(raw, new ConnHistory.Entry(
                            System.currentTimeMillis(), engineKey,
                            exitLoc, dur, downloadBytes(),
                            uploadBytes(), pingMs))).apply();
        } catch (Exception e) {
            Log.w(TAG, "history record failed", e);
        }
    }

    private void stopAll(long gen) {
        ClaimedCores claimed;
        synchronized (stateLock) {
            if (gen != generation) return; // newer start owns the service
            recordHistoryLocked();
            claimed = claimCoresLocked(false);
            running = false;
            connecting = false;
            exitVerified = false;
            exitChecking = false;
            pendingSave = false;
            hasPrev = false;
            connectedName = "";
            connectedSince = 0;
            connectedNetSignature = "";
            setStatus(I18n.t("قطع است"));
        }
        stopClaimedCores(claimed); // outside stateLock
        synchronized (stateLock) {
            // Only drop foreground if no newer start claimed the
            // service (and its notification) meanwhile.
            if (gen == generation) stopForeground(true);
        }
        HexWidgetProvider.refresh(this);
        HexTileService.requestUpdate(this);
    }

    @Override
    public void onRevoke() {
        long gen;
        synchronized (stateLock) {
            gen = ++generation;
            currentGeneration = gen;
            stopRequested = true;
        }
        if (worker != null) worker.interrupt();
        if (watchdogThread != null) watchdogThread.interrupt();
        stopAll(gen);
        stopSelf();
        super.onRevoke();
    }

    @Override
    public void onDestroy() {
        unregisterNetworkCallback();
        long gen;
        synchronized (stateLock) {
            gen = ++generation;
            currentGeneration = gen;
            stopRequested = true;
        }
        if (worker != null) worker.interrupt();
        if (watchdogThread != null) watchdogThread.interrupt();
        stopAll(gen);
        super.onDestroy();
    }

    private void setStatus(String s) {
        statusText = s;
    }

    /** Status from a connect worker: stale generations are discarded. */
    private void setStatus(long gen, String s) {
        synchronized (stateLock) {
            if (gen != generation) return;
            statusText = s;
        }
    }

    private void startForegroundNotification(String text) {
        HexWidgetProvider.refresh(this);
        HexTileService.requestUpdate(this);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Hex Pro VPN", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(channel);
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, VpnEngineService.class);
        stop.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        Notification notif = b
                .setContentTitle("Hex Pro VPN")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentIntent(openPi)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, I18n.t("قطع اتصال"), stopPi)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, notif);
        }
    }

    // CoreCallbackHandler
    @Override
    public long startup() {
        return 0;
    }

    @Override
    public long shutdown() {
        return 0;
    }

    @Override
    public long onEmitStatus(long code, String message) {
        Log.i(TAG, "xray status " + code + ": " + message);
        return 0;
    }
}
