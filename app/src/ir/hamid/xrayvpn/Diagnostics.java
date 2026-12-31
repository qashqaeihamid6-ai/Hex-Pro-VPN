package ir.hamid.xrayvpn;

import android.content.Context;
import android.os.Build;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * One-tap self-diagnosis for the log tab: can the cores execute, does
 * DNS work, is the WARP registration API reachable, do known MASQUE
 * endpoints answer TCP, does UDP leave the device, can a local SOCKS
 * port bind. Every line is a real measurement; the report is meant to
 * be copied/shared when a connect fails. No keys or credentials are
 * included (identity files are only checked for existence/size).
 */
public final class Diagnostics {

    private Diagnostics() {
    }

    public interface Progress {
        void onLine(String reportSoFar);
    }

    public static String run(Context ctx, Progress progress) {
        StringBuilder sb = new StringBuilder();
        line(sb, progress, ScanPlan.diagnosticsHeader(appVersion(ctx)));
        String netKey = Store.networkKey(ctx);
        String lastOk = Store.lastOkEngine(ctx, netKey);
        line(sb, progress, I18n.t("شبکه‌ی فعلی: ") + ScanPlan.networkLabelFa(netKey)
                + (lastOk.isEmpty() ? ""
                   : I18n.t(" · آخرین اتصال موفق روی این شبکه: ")
                     + VpnEngineService.labelOf(lastOk)));
        line(sb, progress, I18n.t("گوشی: ") + Build.MANUFACTURER + " " + Build.MODEL
                + I18n.t(" · اندروید ") + Build.VERSION.RELEASE
                + " (API " + Build.VERSION.SDK_INT + ")"
                + I18n.t(" · معماری ") + Build.SUPPORTED_ABIS[0]);
        File nativeDir = new File(ctx.getApplicationInfo().nativeLibraryDir);
        line(sb, progress, I18n.t("پوشه‌ی هسته‌ها: ") + nativeDir.getAbsolutePath());
        checkBinary(sb, progress, new File(nativeDir, "libaether.so"),
                new String[]{"--version"}, I18n.t("هسته‌ی Aether"));
        checkBinary(sb, progress, new File(nativeDir, "libpsiphon.so"),
                new String[]{"--help"}, I18n.t("هسته‌ی سایفون"));
        checkBinary(sb, progress, new File(nativeDir, "libgojni.so"),
                null, I18n.t("هسته‌ی Xray (کتابخانه)"));

        File aetherDir = new File(ctx.getFilesDir(), "aether");
        for (String name : new String[]{"aether.toml", "aether-masque.toml",
                "aether-masque-gool.toml"}) {
            File f = new File(aetherDir, name);
            line(sb, progress, I18n.t("هویت ") + name + ": "
                    + (f.exists() ? I18n.t("موجود (") + f.length() + I18n.t(" بایت)") : I18n.t("نیست")));
        }

        dns(sb, progress, "api.devices.cloudflare.com");
        dns(sb, progress, "api.cloudflareclient.com");
        dns(sb, progress, "www.cloudflare.com");
        tcp(sb, progress, I18n.t("API ثبت کلادفلر (نام)"), "api.devices.cloudflare.com", 443);
        tcp(sb, progress, I18n.t("API ثبت کلادفلر (IP مستقیم)"), "162.159.137.105", 443);
        // Known MASQUE edge ranges (same families LML-VPN allowlists).
        String[] edges = {"162.159.198.1", "162.159.197.1", "162.159.196.1",
                "162.159.204.1", "188.114.98.1", "188.114.99.1"};
        int okEdges = 0;
        for (String edge : edges) {
            if (tcp(sb, progress, I18n.t("endpoint ماسک ") + edge + ":443", edge, 443)) okEdges++;
        }
        line(sb, progress, I18n.t("endpointهای پاسخ‌گو: ") + okEdges + I18n.t(" از ") + edges.length);
        udpDns(sb, progress);
        localBind(sb, progress);
        // Core traffic counters (proxy outbound) or the honest
        // TrafficStats fallback; no credentials involved.
        line(sb, progress, VpnEngineService.trafficStatsLine());
        firefox(sb, progress, ctx);
        line(sb, progress, I18n.t("پایان تشخیص. اگر وصل نمی‌شوی همین گزارش را بفرست."));
        return sb.toString();
    }

    /** Firefox stages, no credentials: login presence, control-plane
     *  reachability, server list + probe. Pinpoints 3.1 mobile failure. */
    private static void firefox(StringBuilder sb, Progress p, Context ctx) {
        boolean signedIn = FirefoxAuth.isSessionToken(Store.firefoxSession(ctx));
        line(sb, p, "[firefox:login] " + (signedIn
                ? I18n.t("نشست موزیلا موجود است") : I18n.t("نشست موزیلا نیست")));
        String lastErr = Store.firefoxLastError(ctx);
        if (!lastErr.isEmpty()) line(sb, p, I18n.t("آخرین خطای فایرفاکس: ") + lastErr);
        dns(sb, p, "api.accounts.firefox.com");
        tcp(sb, p, "[firefox:token] api.accounts.firefox.com:443",
                "api.accounts.firefox.com", 443);
        tcp(sb, p, "[firefox:guardian] vpn.mozilla.org:443", "vpn.mozilla.org", 443);
        tcp(sb, p, "[firefox:servers] firefox.settings.services.mozilla.com:443",
                "firefox.settings.services.mozilla.com", 443);
        try {
            java.util.List<FirefoxServers.Server> all = FirefoxServers.fetch();
            String country = Store.firefoxCountry(ctx);
            java.util.List<FirefoxServers.Server> cands =
                    FirefoxServers.candidates(all, country, "");
            // Probe beyond the first group of 12 while few answer,
            // within a time budget; report probed/total honestly.
            FirefoxServers.RankResult rr =
                    FirefoxServers.rankGrouped(cands, 12, 4000, 20000, 6);
            java.util.List<FirefoxServers.Server> ranked = rr.ranked;
            line(sb, p, "[firefox:servers] " + all.size() + " servers, "
                    + cands.size() + " candidates"
                    + (country.isEmpty() ? "" : " country=" + country));
            line(sb, p, "[firefox:probe] " + rr.reachable + "/" + rr.probed
                    + " reachable (probed " + rr.probed + "/" + rr.total
                    + " in " + rr.groups + " group(s))"
                    + (ranked.isEmpty() || ranked.get(0).probeMs < 0 ? ""
                       : " best=" + ranked.get(0).key() + " "
                         + ranked.get(0).probeMs + "ms"));
        } catch (Exception e) {
            line(sb, p, "[firefox:servers] " + e.getMessage());
        }
        if (signedIn) {
            try {
                String at = FirefoxAuth.mintAccessToken(Store.firefoxSession(ctx));
                line(sb, p, "[firefox:token] OK");
                FirefoxAuth.Pass pass = FirefoxAuth.fetchPass(at);
                line(sb, p, "[firefox:guardian] OK · " + I18n.t("سهمیه: ")
                        + FirefoxAuth.quotaText(pass));
            } catch (Exception e) {
                line(sb, p, e.getMessage());
            }
        }
    }

    private static void line(StringBuilder sb, Progress p, String text) {
        sb.append(text).append('\n');
        if (p != null) p.onLine(sb.toString());
    }

    private static void checkBinary(StringBuilder sb, Progress p, File bin,
                                    String[] args, String label) {
        if (!bin.exists()) {
            line(sb, p, label + I18n.t(": فایل پیدا نشد ✗"));
            return;
        }
        String base = label + I18n.t(": موجود (") + (bin.length() / 1048576)
                + I18n.t(" مگابایت، اجرایی=") + bin.canExecute() + ")";
        if (args == null) {
            line(sb, p, base);
            return;
        }
        try {
            String[] cmd = new String[args.length + 1];
            cmd[0] = bin.getAbsolutePath();
            System.arraycopy(args, 0, cmd, 1, args.length);
            Process proc = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            StringBuilder out = new StringBuilder();
            Thread reader = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(
                        proc.getInputStream(), StandardCharsets.UTF_8))) {
                    String l;
                    while ((l = r.readLine()) != null && out.length() < 400) {
                        out.append(l).append(' ');
                    }
                } catch (Exception ignored) {
                }
            });
            reader.start();
            boolean done = Compat.waitFor(proc, 6, TimeUnit.SECONDS);
            if (!done) proc.destroy(); // destroyForcibly is API 26
            reader.join(1000);
            String first = out.toString().trim();
            if (first.length() > 120) first = first.substring(0, 120);
            line(sb, p, base + I18n.t(" · اجرا: ")
                    + (done ? I18n.t("کد خروج ") + proc.exitValue() : I18n.t("بدون خروج (در حال اجرا بود)"))
                    + (first.isEmpty() ? "" : " · " + ScanPlan.maskLog(first)));
        } catch (Exception e) {
            line(sb, p, base + I18n.t(" · اجرا نشد ✗ ") + e.getMessage());
        }
    }

    private static void dns(StringBuilder sb, Progress p, String host) {
        long t0 = System.currentTimeMillis();
        try {
            InetAddress[] all = InetAddress.getAllByName(host);
            StringBuilder ips = new StringBuilder();
            for (InetAddress a : all) {
                if (ips.length() > 0) ips.append(", ");
                ips.append(a.getHostAddress());
            }
            line(sb, p, "DNS " + host + ": " + ips
                    + " (" + (System.currentTimeMillis() - t0) + "ms)");
        } catch (Exception e) {
            line(sb, p, "DNS " + host + I18n.t(": پاسخ نداد ✗ ") + e.getMessage());
        }
    }

    private static boolean tcp(StringBuilder sb, Progress p, String label,
                               String host, int port) {
        long t0 = System.currentTimeMillis();
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), 5000);
            line(sb, p, label + I18n.t(": وصل شد ✓ (")
                    + (System.currentTimeMillis() - t0) + "ms)");
            return true;
        } catch (Exception e) {
            line(sb, p, label + I18n.t(": نشد ✗ ") + e.getClass().getSimpleName());
            return false;
        }
    }

    private static void udpDns(StringBuilder sb, Progress p) {
        try (DatagramSocket sock = new DatagramSocket()) {
            sock.setSoTimeout(5000);
            byte[] q = new byte[]{
                    0x12, 0x34, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00,
                    0x00, 0x00, 0x00, 0x00, 7, 'e', 'x', 'a', 'm', 'p',
                    'l', 'e', 3, 'c', 'o', 'm', 0x00, 0x00, 0x01, 0x00, 0x01};
            sock.send(new DatagramPacket(q, q.length,
                    InetAddress.getByName("1.1.1.1"), 53));
            byte[] buf = new byte[512];
            DatagramPacket resp = new DatagramPacket(buf, buf.length);
            long t0 = System.currentTimeMillis();
            sock.receive(resp);
            line(sb, p, I18n.t("UDP/DNS به 1.1.1.1: پاسخ گرفت ✓ (")
                    + (System.currentTimeMillis() - t0) + "ms)");
        } catch (Exception e) {
            line(sb, p, I18n.t("UDP/DNS به 1.1.1.1: پاسخ نداد ✗ (UDP روی این شبکه بسته/کند است)"));
        }
    }

    private static void localBind(StringBuilder sb, Progress p) {
        try (java.net.ServerSocket ss = new java.net.ServerSocket(0)) {
            line(sb, p, I18n.t("پورت محلی SOCKS: آزاد است ✓ (پورت ") + ss.getLocalPort() + ")");
        } catch (Exception e) {
            line(sb, p, I18n.t("پورت محلی SOCKS: ساخته نشد ✗ ") + e.getMessage());
        }
    }

    /** Real installed versionName (the header used to hardcode 2.3). */
    private static String appVersion(Context ctx) {
        try {
            return ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }
}
