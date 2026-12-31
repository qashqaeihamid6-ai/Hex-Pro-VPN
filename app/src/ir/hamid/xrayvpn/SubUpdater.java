package ir.hamid.xrayvpn;

import android.content.Context;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import libv2ray.Libv2ray;

/**
 * v5.0 subscription refresh engine, shared by the Profiles tab
 * (manual update) and VpnEngineService (automatic update after
 * every successful connection, any engine).
 *
 * Fetch route: when a tunnel is up, subscriptions are fetched
 * THROUGH the local SOCKS inbound (the app itself is excluded
 * from its own TUN, so a direct fetch would bypass the engine
 * and hit the filtered network). Direct is only the fallback
 * when no engine is running (manual refresh while disconnected).
 * HTTPS only, size-capped, one attempt per subscription; a
 * failed subscription keeps its old profiles (Subscriptions
 * .merge). After merging, newly seen subscription profiles are
 * ping-tested (parallel, capped) and the best is selected when
 * the selection is auto-managed (Subscriptions.shouldSelectBest).
 */
public final class SubUpdater {

    public interface Done {
        /** Called on the refresh thread with a fa summary line. */
        void onDone(boolean ok, String summaryFa, int totalProfiles);
    }

    private static final AtomicBoolean REFRESHING =
            new AtomicBoolean(false);
    private static final int MAX_BODY_BYTES = 2 * 1024 * 1024;
    private static final int PING_CAP = 60;

    private SubUpdater() {}

    public static boolean isRefreshing() {
        return REFRESHING.get();
    }

    /**
     * Refresh all configured subscriptions in the background.
     * Returns false (and does nothing) if a refresh is already
     * running, so connect-time auto-update + manual taps can
     * never pile up.
     */
    public static boolean refreshAsync(final Context ctx,
                                       final boolean viaTunnel,
                                       final Done done) {
        if (!REFRESHING.compareAndSet(false, true)) return false;
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            String summary;
            boolean ok = false;
            int total = 0;
            try {
                Result r = refresh(app, viaTunnel);
                ok = r.ok;
                summary = r.summaryFa;
                total = r.totalProfiles;
            } catch (Throwable t) {
                summary = "به‌روزرسانی اشتراک‌ها ناموفق بود";
            } finally {
                REFRESHING.set(false);
            }
            VpnEngineService.logEvent("[subs] " + summary);
            if (done != null) done.onDone(ok, summary, total);
        }, "sub-refresh").start();
        return true;
    }

    static final class Result {
        boolean ok;
        String summaryFa = "";
        int totalProfiles;
    }

    /** Blocking refresh; call off the UI thread. */
    static Result refresh(Context ctx, boolean viaTunnel) {
        Result r = new Result();
        List<String> subs = Store.subscriptions(ctx);
        if (subs.isEmpty()) {
            r.summaryFa = "لینک اشتراکی تنظیم نشده است";
            r.totalProfiles = Store.load(ctx).size();
            return r;
        }
        // v5.2: fetch all subscriptions in parallel under one
        // budget. Sequential fetching stacked every blocked
        // route's timeout (4 subs x 2 routes x 35s) and looked
        // exactly like "subscriptions never update".
        Map<String, String> fetched = new ConcurrentHashMap<>();
        int failed = 0;
        ExecutorService fetchPool = Executors.newFixedThreadPool(
                Math.min(4, subs.size()));
        Map<String, Future<?>> pending = new HashMap<>();
        for (final String url : subs) {
            pending.put(url, fetchPool.submit(() -> {
                try {
                    fetched.put(url, fetch(url, viaTunnel));
                } catch (Exception e) {
                    VpnEngineService.logEvent("[subs] fetch failed "
                            + Subscriptions.label(url) + ": "
                            + e.getMessage());
                }
                return null;
            }));
        }
        long fetchDeadline = System.currentTimeMillis()
                + Subscriptions.FETCH_BUDGET_MS;
        for (Map.Entry<String, Future<?>> e : pending.entrySet()) {
            long wait = fetchDeadline - System.currentTimeMillis();
            try {
                e.getValue().get(Math.max(0, wait),
                        TimeUnit.MILLISECONDS);
            } catch (Exception timeout) {
                e.getValue().cancel(true);
                VpnEngineService.logEvent("[subs] fetch timed out "
                        + Subscriptions.label(e.getKey()));
            }
            if (!fetched.containsKey(e.getKey())) failed++;
        }
        fetchPool.shutdownNow();
        VpnEngineService.logEvent("[subs] fetched " + fetched.size()
                + "/" + subs.size() + (viaTunnel
                        ? " via tunnel SOCKS" : " direct"));
        if (fetched.isEmpty()) {
            r.summaryFa = "گرفتن اشتراک‌ها ناموفق بود؛ کانفیگ‌های قبلی حفظ شدند";
            r.totalProfiles = Store.load(ctx).size();
            return r;
        }
        Subscriptions.Merge merged = Subscriptions.merge(
                Store.load(ctx), subs, fetched);
        List<Profile> profiles = merged.profiles;
        Store.save(ctx, profiles);
        Store.setSubsUpdatedAt(ctx, System.currentTimeMillis());

        // Ping newly seen subscription profiles, then v5.1:
        // sort by ping ascending and delete no-ping sub configs
        // (manual profiles never deleted), then select best.
        int pinged = pingUnknown(ctx, profiles);
        Subscriptions.Pruned pruned = Subscriptions.sortAndPrune(profiles);
        profiles = pruned.profiles;
        Store.saveDurable(ctx, profiles);
        String best = Subscriptions.bestLink(profiles);
        boolean selectedBest = false;
        if (best != null && Subscriptions.shouldSelectBest(
                profiles, Store.selectedLink(ctx))) {
            Store.setSelectedLink(ctx, best);
            selectedBest = true;
        }
        r.ok = true;
        r.totalProfiles = profiles.size();
        r.summaryFa = "اشتراک‌ها به‌روز شدند: "
                + merged.added + " کانفیگ از " + fetched.size()
                + " اشتراک"
                + (failed > 0 ? " (" + failed + " ناموفق، قبلی‌ها حفظ شدند)" : "")
                + (pruned.deletedNoPing > 0
                        ? "؛ " + pruned.deletedNoPing
                                + " کانفیگ بی‌پینگ حذف شد" : "")
                + (selectedBest ? "؛ بهترین پینگ انتخاب شد" : "");
        return r;
    }

    /** Parallel delay-test for sub profiles without a ping yet. */
    private static int pingUnknown(Context ctx, List<Profile> profiles) {
        List<Profile> targets = new ArrayList<>();
        for (Profile p : profiles) {
            if (p.source != null && !p.source.isEmpty() && p.ping < 0) {
                targets.add(p);
                if (targets.size() >= PING_CAP) break;
            }
        }
        if (targets.isEmpty()) return 0;
        App.initCore(ctx);
        ExecutorService pool = Executors.newFixedThreadPool(4); // v5.1 battery
        // v5.2 bounded: measureOutboundDelay cannot be interrupted
        // and the old latch.await() had NO timeout, so one hung
        // delay-test wedged the refresh (REFRESHING stuck true)
        // and every later auto/manual update silently never ran.
        // Results land in a side map and are applied only for
        // tests that finished inside the budget; unfinished
        // configs stay untested (-1), never deleted unproven,
        // and late threads cannot mutate the saved list.
        Map<Profile, Long> results = new ConcurrentHashMap<>();
        CountDownLatch latch = new CountDownLatch(targets.size());
        for (final Profile p : targets) {
            pool.execute(() -> {
                try {
                    LinkParser.Parsed parsed = LinkParser.parse(p.link);
                    long delay = Libv2ray.measureOutboundDelay(
                            ConfigBuilder.buildDelayConfig(parsed.outbound),
                            "https://www.gstatic.com/generate_204");
                    results.put(p, delay > 0 ? delay : -2L);
                } catch (Throwable t) {
                    results.put(p, -2L);
                } finally {
                    latch.countDown();
                }
            });
        }
        boolean finished = false;
        try {
            finished = latch.await(Subscriptions.PING_BUDGET_MS,
                    TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        pool.shutdownNow();
        int applied = 0;
        for (Map.Entry<Profile, Long> e : results.entrySet()) {
            e.getKey().ping = e.getValue();
            applied++;
        }
        if (!finished) {
            VpnEngineService.logEvent("[subs] ping budget hit: "
                    + applied + "/" + targets.size()
                    + " tested, rest left untested");
        }
        return applied;
    }

    private static String fetch(String urlStr, boolean viaTunnel)
            throws Exception {
        if (!Subscriptions.isValidUrl(urlStr)) {
            throw new Exception("subscription must be https");
        }
        Exception last = null;
        // Tunnel route first when connected; direct as fallback so
        // a dead local inbound never blocks the update entirely.
        boolean[] routes = Subscriptions.fetchRoutes(viaTunnel);
        for (boolean proxy : routes) {
            try {
                return fetchOnce(urlStr, proxy);
            } catch (Exception e) {
                last = e;
            }
        }
        throw last != null ? last : new Exception("fetch failed");
    }

    private static String fetchOnce(String urlStr, boolean viaSocks)
            throws Exception {
        ChainAuth.installAuthenticator();
        HttpURLConnection conn = viaSocks
                ? (HttpURLConnection) new URL(urlStr).openConnection(
                        new Proxy(Proxy.Type.SOCKS,
                                new InetSocketAddress("127.0.0.1",
                                        ConfigBuilder.SOCKS_PORT)))
                : (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(Subscriptions.FETCH_CONNECT_MS);
        conn.setReadTimeout(Subscriptions.FETCH_READ_MS);
        conn.setRequestProperty("User-Agent", "HexProVPN/5.2");
        conn.setRequestProperty("Accept-Encoding", "identity");
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code);
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(conn.getInputStream(),
                        StandardCharsets.UTF_8))) {
            char[] buf = new char[8192];
            int n;
            while ((n = br.read(buf)) > 0) {
                sb.append(buf, 0, n);
                if (sb.length() > MAX_BODY_BYTES) {
                    throw new Exception("subscription too large");
                }
            }
        } finally {
            conn.disconnect();
        }
        return sb.toString();
    }
}
