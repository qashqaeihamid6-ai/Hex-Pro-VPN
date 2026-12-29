package ir.hamid.xrayvpn;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.TrafficStats;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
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
 *  - aether: Aether core gool mode (WireGuard inside MASQUE via NAT64).
 *  - auto:   masque -> warp -> gool -> xray profile, first that really works.
 * For the Aether modes the core exposes a local SOCKS5 proxy and Xray's TUN
 * inbound forwards everything into it, so the whole device is covered.
 * This app is excluded from the TUN so the cores' own sockets do not loop.
 */
public class VpnEngineService extends VpnService implements CoreCallbackHandler {

    public static final String ACTION_START = "ir.hamid.xrayvpn.START";
    public static final String ACTION_STOP = "ir.hamid.xrayvpn.STOP";
    public static final String ACTION_STATE = "ir.hamid.xrayvpn.STATE";
    public static final String EXTRA_ENGINE = "engine";       // auto|xray|warp|masque|aether
    public static final String EXTRA_PROFILE_LINK = "link";   // for xray / auto fallback
    public static final String EXTRA_PROFILE_NAME = "name";
    public static final String EXTRA_SCAN = "scan";           // turbo|balanced|thorough
    public static final String EXTRA_RESCAN = "rescan";       // ignore cached gateway
    public static final String EXTRA_NEW_KEY = "newkey";      // wipe WARP identity first
    public static final String EXTRA_PSIPHON_REGION = "psiphon_region"; // "" = auto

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
    public static volatile String statusText = I18n.t("قطع است");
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
    private volatile long generation = 0;
    private String pendingNetKey = "";
    private boolean pendingSave = false; // saveLastOk only once verified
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
            return true;
        }
    }

    private void markUnverified(long gen) {
        synchronized (stateLock) {
            if (gen == generation) exitVerified = false;
        }
    }

    /** Is a SOCKS5 listener really answering on this local port? */
    static boolean socksListening(int port) {
        try (java.net.Socket sock = new java.net.Socket()) {
            sock.connect(new java.net.InetSocketAddress("127.0.0.1", port), 400);
            sock.setSoTimeout(400);
            sock.getOutputStream().write(new byte[]{5, 1, 0});
            sock.getOutputStream().flush();
            int v = sock.getInputStream().read();
            int m = sock.getInputStream().read();
            return v == 5 && m == 0;
        } catch (Exception e) {
            return false;
        }
    }

    public static long uploadBytes() {
        long tx = TrafficStats.getUidTxBytes(Process.myUid());
        return tx == TrafficStats.UNSUPPORTED ? 0 : Math.max(0, tx - baseTx);
    }

    public static long downloadBytes() {
        long rx = TrafficStats.getUidRxBytes(Process.myUid());
        return rx == TrafficStats.UNSUPPORTED ? 0 : Math.max(0, rx - baseRx);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            requestStop();
            return START_NOT_STICKY;
        }
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        final String engine = str(intent.getStringExtra(EXTRA_ENGINE), "auto");
        final String link = str(intent.getStringExtra(EXTRA_PROFILE_LINK), "");
        final String name = str(intent.getStringExtra(EXTRA_PROFILE_NAME), "");
        final String scan = str(intent.getStringExtra(EXTRA_SCAN), "balanced");
        final boolean rescan = intent.getBooleanExtra(EXTRA_RESCAN, false);
        final boolean newKey = intent.getBooleanExtra(EXTRA_NEW_KEY, false);
        final String psiphonRegion = str(intent.getStringExtra(EXTRA_PSIPHON_REGION), "");
        final long gen;
        synchronized (stateLock) {
            // Guard against a second START racing the connect worker:
            // two workers would fight over the core process and TUN.
            // An ignored START does not claim a generation, so it
            // cannot invalidate the in-flight connect.
            if (connecting) {
                logEvent(I18n.t("درخواست اتصال دوم نادیده گرفته شد؛ اتصال در حال انجام است"));
                return START_STICKY;
            }
            gen = ++generation;
            currentGeneration = gen;
            stopRequested = false;
            // Snapshot a running engine for the Firefox-switch path.
            hasPrev = running;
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
            broadcast();
        }
        worker = new Thread(
                () -> connect(gen, engine, link, name, scan, rescan, newKey,
                        psiphonRegion),
                "vpn-connect");
        worker.start();
        return START_STICKY;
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
                                      String psiphonRegion) {
        // Manual Firefox switch from a running (non-Firefox) engine:
        // keep the previous cores up until Firefox has verified its
        // exit, so Mozilla control-plane can ride the previous SOCKS
        // and a Firefox failure restores the previous connection
        // instead of dropping it (issue 12). Every other path stops
        // cores first, as before.
        boolean keepPrev = hasPrev && "firefox".equals(engine)
                && !"firefox".equals(prevEngineKey);
        try {
            checkCancelled(gen);
            if (!keepPrev) stopCoresOnly(gen);
            else logEvent(I18n.t("موتور قبلی تا تأیید خروجی فایرفاکس روشن می‌ماند"));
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
            final String rememberedEngine = Store.lastOkEngine(this, netKey);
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
                try {
                    startMode(gen, mode, link, name, scan, rescan,
                            "auto".equals(engine), psiphonRegion,
                            mode.equals(rememberedEngine) ? rememberedEndpoint : "",
                            netKey, keepPrev);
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
            synchronized (stateLock) {
                checkCancelled(gen);
                baseTx = nz(TrafficStats.getUidTxBytes(Process.myUid()));
                baseRx = nz(TrafficStats.getUidRxBytes(Process.myUid()));
                connectedSince = System.currentTimeMillis();
                running = true;
                connecting = false;
                hasPrev = false;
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
                broadcast();
                watchdogThread = new Thread(() -> exitRefreshLoop(gen),
                        "exit-refresh");
                watchdogThread.start();
            }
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
                    broadcast();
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
                broadcast();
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
            stopFirefoxProxyOnly();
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
            logEvent(I18n.t("فایرفاکس وصل نشد؛ اتصال قبلی برقرار ماند: ")
                    + (failure.getMessage() == null
                            ? failure.toString() : failure.getMessage()));
            setStatus(exitVerified ? I18n.t("محافظت شده")
                    : unverifiedStatusText());
            startForegroundNotification(engineLabel + " · " + connectedName);
            broadcast();
            watchdogThread = new Thread(() -> exitRefreshLoop(gen),
                    "exit-refresh");
            watchdogThread.start();
        }
    }

    private static long nz(long v) {
        return v == TrafficStats.UNSUPPORTED ? 0 : v;
    }

    public static String labelOf(String mode) {
        switch (mode) {
            case "masque": return "WARP · MASQUE";
            case "warp": return "WARP · WireGuard";
            case "aether": return "Aether · gool";
            case "psiphon": return I18n.t("سایفون");
            case "psiphon-warp": return I18n.t("سایفون روی وارپ");
            case "warp-psiphon": return I18n.t("وارپ روی سایفون");
            case "xray": return "Xray";
            case "firefox": return I18n.t("فایرفاکس");
            default: return mode;
        }
    }

    private void startMode(long gen, String mode, String link, String name,
                           String scan, boolean rescan, boolean strict,
                           String psiphonRegion, String rememberedEndpoint,
                           String netKey, boolean keepPrev)
            throws Exception {
        checkCancelled(gen);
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
            if (!verifyExit(gen, ConfigBuilder.SOCKS_PORT, 20000)) {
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
        int aetherSocks = freePort();
        int aetherHttp = freePort();
        int psiphonSocks = freePort();
        int psiphonHttp = freePort();
        int socksPort = aetherSocks;
        int probeHttpPort = aetherHttp;
        switch (mode) {
            case "warp": modeFlags.add("--wg"); break;
            case "aether": modeFlags.add("--gool"); break;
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
        // Provision the WARP key first, on its own, so a blocked registration
        // API is reported as exactly that instead of a generic scan failure.
        // Psiphon-only needs no key at all.
        if (ScanPlan.needsIdentity(mode)) ensureIdentity(gen, mode);
        List<ScanPlan.Stage> stages = new ArrayList<>(
                ScanPlan.stages(mode, scan, rescan, strict));
        // v2.8: dial the remembered clean gateway directly first
        // (--peer skips scanning); short cap, normal stages follow.
        if (!rescan) {
            ScanPlan.Stage peer = ScanPlan.peerStage(mode, rememberedEndpoint);
            if (peer != null) {
                stages.add(0, peer);
                logEvent(I18n.t("endpoint ذخیره‌شده‌ی این شبکه اول امتحان می‌شود: ")
                        + rememberedEndpoint);
            } else if ("mobile".equals(netKey)) {
                // v3.0 field intel (MCI): known-good MASQUE gateways
                // dialled directly before scanning on mobile data.
                java.util.List<ScanPlan.Stage> known =
                        ScanPlan.knownGoodPeerStages(mode);
                stages.addAll(0, known);
            }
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
                    winner = SniProbe.probe(SniProbe.GATEWAY,
                            SniProbe.SNI_LIST, 4000, 1500);
                }
                if (winner != null && !winner.isEmpty()) {
                    logEvent(I18n.t("SNI برنده: ") + winner);
                    getSharedPreferences("hamid_xray", MODE_PRIVATE).edit()
                            .putString("sni_ok_" + netKey, winner).apply();
                    for (ScanPlan.Stage st : stages) {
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
        checkCancelled(gen);
        Exception stageFailure = runStages(gen, mode, modeFlags, stages, psiphonRegion,
                aetherSocks, aetherHttp, probeHttpPort, socksPort,
                ScanPlan.usesPsiphonRegion(mode)
                        && psiphonRegion != null && !psiphonRegion.isEmpty()
                        ? ScanPlan.regionFirstPassCapMs(mode, strict) : 0);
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
            stageFailure = runStages(gen, mode, modeFlags, stages, "",
                    aetherSocks, aetherHttp, probeHttpPort, socksPort, 0);
            if (stageFailure == null) {
                logEvent(I18n.t("با کشور خودکار سایفون وصل شد"));
            }
        }
        if (stageFailure != null) {
            throw new Exception(ScanPlan.explainFailure(labelOf(mode), logTail)
                    + "\n(" + stageFailure.getMessage() + ")");
        }
        checkCancelled(gen);
        String config = ConfigBuilder.buildSocksChainConfig(socksPort);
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
                        // One refresh at a time: proxy threads race
                        // here on expiry/401, and parallel mint+fetch
                        // would overwrite firefoxPass/access token.
                        // Expiry is re-checked inside the lock, so
                        // waiters reuse the pass the first thread got.
                        synchronized (firefoxPassLock) {
                            checkCancelled(gen);
                            long now = System.currentTimeMillis() / 1000;
                            if (firefoxPass == null
                                    || firefoxPass.expiresAtSec - now < 120) {
                                firefoxAccessToken =
                                        FirefoxAuth.mintAccessToken(firefoxSessionToken);
                                firefoxPass = FirefoxAuth.fetchPass(firefoxAccessToken);
                                firefoxQuota = FirefoxAuth.quotaText(firefoxPass);
                                logEvent("[firefox:guardian] pass refreshed");
                            }
                            return firefoxPass.token;
                        }
                    }
                    public void passRefused(String token) {
                        if (!isCurrent(gen)) return;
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
                    // proxy) and take over the TUN.
                    synchronized (stateLock) {
                        checkCancelled(gen);
                        stopCoresOnlyLocked(true);
                        tunReplaced = true;
                    }
                }
                // tcpDns: the Firefox proxy rejects UDP, so Xray's
                // built-in DNS must run over TCP (tcp://1.1.1.1 …).
                String config = ConfigBuilder.buildSocksChainConfig(socks, true);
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

    /** Run one engine's stages; returns null on success, else failure. */
    private Exception runStages(long gen, String mode, List<String> modeFlags,
                                List<ScanPlan.Stage> stages, String region,
                                int aetherSocks, int aetherHttp,
                                int probeHttpPort, int socksPort,
                                long timeoutCapMs) throws Exception {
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
            try {
                startAether(gen, mode, modeFlags, stage.extraArgs, region,
                        aetherSocks, aetherHttp);
                waitForTunnel(gen, mode, probeHttpPort, socksPort, timeout);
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
            boolean validated = "aether".equals(mode) ? innerValidated : coreValidated;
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
                NetUtil.Trace t = NetUtil.probeTunnel(mode, httpPort, socksPort,
                        4000, !validated);
                if (validated) probedAfterValidation = true;
                if (t != null && !"warp-off".equals(t.verification)) {
                    if (!t.ip.isEmpty()) { exitIp = t.ip; exitLoc = t.loc; }
                    pingMs = t.pingMs;
                    logEvent(I18n.t("خروجی تأیید شد (") + t.verification + ")"
                            + (t.ip.isEmpty() ? "" : " IP=" + t.ip + " " + t.loc));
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
                    pingMs = -1;
                    markUnverified(gen);
                    return;
                }
            }
            Thread.sleep(validated || socksReady ? 700 : 1200);
        }
        throw new Exception(("psiphon".equals(mode)
                ? I18n.t("تونل سایفون در این مرحله برقرار نشد (")
                : I18n.t("در این مرحله endpoint سالمی پیدا نشد ("))
                + (timeoutMs / 1000) + I18n.t(" ثانیه اسکن شد)"));
    }

    private static int freePort() {
        try (java.net.ServerSocket ss = new java.net.ServerSocket(0)) {
            return ss.getLocalPort();
        } catch (Exception e) {
            return AETHER_SOCKS_PORT;
        }
    }

    /**
     * Register the WARP identity (key generation + device enrollment) as a
     * separate step with TLS fragmentation, retrying once. Skipped when an
     * identity from a previous version/run already exists, so the user's
     * saved key is preserved.
     */
    private void ensureIdentity(long gen, String mode) throws Exception {
        File identity = new File(aetherDir(), ScanPlan.identityFile(mode));
        if (identity.exists() && identity.length() > 0) return;
        scanStageLabel = I18n.t("ساخت کلید و ثبت دستگاه WARP");
        setStatus(gen, I18n.t("ساخت کلید و ثبت دستگاه WARP…"));
        // Attempt 1: normal registration with fragmentation.
        // Attempt 2: bypass possibly-poisoned DNS for the registration API
        //   by dialling a known Cloudflare API address directly while
        //   keeping the real SNI/Host (core --api-address/--api-sni).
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
                } else if (attempt == 2) {
                    cmd.add("--api-address");
                    cmd.add("162.159.137.105");
                    cmd.add("--api-sni");
                    cmd.add("api.devices.cloudflare.com");
                    cmd.add("--api-host");
                    cmd.add("api.devices.cloudflare.com");
                }
                logEvent(I18n.t("ثبت کلید WARP، تلاش ") + attempt
                        + ("warp-psiphon".equals(mode) ? I18n.t(" از مسیر سایفون")
                           : attempt == 2 ? I18n.t(" با آدرس مستقیم API") : ""));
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
                    boolean done = Compat.waitFor(proc,
                            "warp-psiphon".equals(mode) ? 240 : 90, TimeUnit.SECONDS);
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
                    // stopCoresOnlyLocked also destroys registerProcess
                    // on the stop path, for promptness.)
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
                NetUtil.Trace t = NetUtil.probeTunnel("xray", 0, socksPort, 7000);
                if (t != null && !"warp-off".equals(t.verification)) {
                    if (!t.ip.isEmpty()) { exitIp = t.ip; exitLoc = t.loc; }
                    pingMs = t.pingMs;
                    markVerified(gen);
                    return true;
                }
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                throw new CancelledException();
            } catch (Exception e) {
                try {
                    Thread.sleep(2000);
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
                broadcast();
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
                broadcast();
            }
            try {
                Thread.sleep(failures > 0 ? 10000 : 30000);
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
     *  servers persist + fronted-meek-first initial phase). */
    private File writePsiphonOverlay(String mode) {
        try {
            File overlay = new File(aetherDir(), "psiphon-overlay.json");
            java.io.FileWriter w = new java.io.FileWriter(overlay);
            w.write(PsiphonConfig.overlayJson(mode));
            w.close();
            return overlay;
        } catch (Exception e) {
            Log.w(TAG, "psiphon overlay write failed", e);
            return null;
        }
    }

    private void startAether(long gen, String mode, List<String> modeFlags,
                             List<String> stageArgs, String psiphonRegion,
                             int socksPort, int httpPort) throws Exception {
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
        // v2.8: near core defaults (30 s startup / 10 s validation).
        // The old 120/25 made the core sit on a dead gateway long
        // after UAC-style early-stop would have moved on.
        cmd.add("--startup-secs");
        cmd.add("45");
        cmd.add("--validate-secs");
        cmd.add("12");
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
        synchronized (stateLock) {
            // Serialized with stop: a cancelled generation must never
            // resurrect a core after stopAll ran.
            checkCancelled(gen);
            aetherProcess = pb.start();
        }
        final java.lang.Process proc = aetherProcess;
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
                    } else {
                        broadcast();
                    }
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
        synchronized (stateLock) {
            // Serialized with stop: no TUN resurrection after cancel.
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
            tunInterface = builder.establish();
            if (tunInterface == null) {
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
            int tunFd = tunInterface.getFd();
            controller = Libv2ray.newCoreController(this);
            controller.startLoop(config, tunFd);
        }
    }

    /** Stop cores only if gen is still current (stale cleanup must
     *  never kill a newer generation's cores). */
    private void stopCoresOnly(long gen) {
        synchronized (stateLock) {
            if (gen != generation) return;
            stopCoresOnlyLocked(false);
        }
    }

    private void stopFirefoxProxyOnly() {
        synchronized (stateLock) {
            if (firefoxProxy != null) {
                firefoxProxy.stop();
                firefoxProxy = null;
            }
        }
    }

    /** Clean a partial TUN/controller we started (Firefox retry). */
    private void stopTunOnly(long gen) {
        synchronized (stateLock) {
            if (gen != generation) return;
            if (controller != null) {
                try { controller.stopLoop(); } catch (Throwable ignored) {}
                controller = null;
            }
            if (tunInterface != null) {
                try { tunInterface.close(); } catch (Exception ignored) {}
                tunInterface = null;
            }
        }
    }

    /** Caller holds stateLock. keepFirefoxProxy preserves the new
     *  Firefox proxy while the previous engine is torn down. */
    private void stopCoresOnlyLocked(boolean keepFirefoxProxy) {
        if (registerProcess != null) {
            // Kill an in-flight WARP registration on cancel/stop.
            // Destroy only, no wait under stateLock; ensureIdentity's
            // finally clears the field (identity-checked).
            try { registerProcess.destroy(); } catch (Exception ignored) {}
        }
        if (!keepFirefoxProxy && firefoxProxy != null) {
            firefoxProxy.stop();
            firefoxProxy = null;
        }
        if (controller != null) {
            try {
                controller.stopLoop();
            } catch (Throwable ignored) {
            }
            controller = null;
        }
        if (tunInterface != null) {
            try {
                tunInterface.close();
            } catch (Exception ignored) {
            }
            tunInterface = null;
        }
        if (aetherProcess != null) {
            try {
                aetherProcess.destroy();
                if (!Compat.waitFor(aetherProcess, 3, TimeUnit.SECONDS)) {
                    aetherProcess.destroy(); // destroyForcibly is API 26
                }
            } catch (Exception ignored) {
            }
            aetherProcess = null;
        }
        if (!keepFirefoxProxy) FirefoxAuth.controlSocksPort = 0;
    }

    private void stopAll(long gen) {
        synchronized (stateLock) {
            if (gen != generation) return; // newer start owns the service
            stopCoresOnlyLocked(false);
            running = false;
            connecting = false;
            exitVerified = false;
            exitChecking = false;
            pendingSave = false;
            hasPrev = false;
            connectedName = "";
            connectedSince = 0;
            setStatus(I18n.t("قطع است"));
            broadcast();
            stopForeground(true);
        }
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
        broadcast();
    }

    /** Status from a connect worker: stale generations are discarded. */
    private void setStatus(long gen, String s) {
        synchronized (stateLock) {
            if (gen != generation) return;
            statusText = s;
            broadcast();
        }
    }

    private void broadcast() {
        Intent i = new Intent(ACTION_STATE);
        i.setPackage(getPackageName());
        sendBroadcast(i);
    }

    private void startForegroundNotification(String text) {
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
