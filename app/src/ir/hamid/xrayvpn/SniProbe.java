package ir.hamid.xrayvpn;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Parallel SNI probe (v3.1, idea: armanlife/arman-vpn-client,
 * GPL-3.0, ideas only). Simultaneous TLS handshakes with candidate
 * SNIs against a known MASQUE gateway; first preferred name that
 * handshakes wins, so the engine starts once with a name the
 * filter passes instead of burning stages on a killed default.
 * Measured (arman, Irancell 2026-12): android.chat.openai.com
 * through every time; default www.cloudflare.com cut ~20 s in.
 */
public final class SniProbe {

    public static final String GATEWAY = "162.159.198.2";
    public static final String[] SNI_LIST = {
            "android.chat.openai.com", "openai.com", "ws.chatgpt.com",
            "www.chess.com", "grok.com", "nodejs.org", "hubspot.com",
            // Iran-validated fronting names (Lantern/Psiphon data)
            "snapp.ir", "digikala.com", "aparat.com", "varzesh3.com",
    };

    private SniProbe() {}

    public static String sniListArg() {
        return Compat.join(",", SNI_LIST);
    }

    /**
     * v4.3 (fastest known path first, LML idea): a name that already
     * handshook on this network is trusted without re-probing, so a
     * repeat connect skips the probe delay entirely. Probe only when
     * nothing is remembered for this network yet.
     */
    public static boolean shouldProbe(String rememberedSni) {
        return rememberedSni == null || rememberedSni.trim().isEmpty();
    }

    /**
     * Probe one name; true if the filter lets the TLS handshake
     * reach a real server. HTTPS endpoint identification is ON
     * (v4.5) against the SNI name (or the gateway IP for empty
     * SNI): a handshake that completes is fully verified. Fronting
     * names (e.g. snapp.ir) are not the gateway's identity, so the
     * gateway legitimately presents a CA-valid certificate for a
     * different name — that CertificateException still proves the
     * SNI passed the filter and a real TLS server answered, which
     * is all this probe decides. No application data is ever sent
     * and no trust decision is made from the probe result; the
     * actual MASQUE connection does its own verification.
     */
    public static boolean probeOne(String gateway, String sni, int timeoutMs) {
        Socket raw = new Socket();
        try {
            raw.connect(new InetSocketAddress(gateway, 443), timeoutMs);
            raw.setSoTimeout(timeoutMs);
            SSLSocketFactory f = (SSLSocketFactory) SSLSocketFactory.getDefault();
            String peerHost = (sni != null && !sni.isEmpty()) ? sni : gateway;
            SSLSocket tls = (SSLSocket) f.createSocket(raw, peerHost, 443, true);
            SSLParameters p = tls.getSSLParameters();
            p.setEndpointIdentificationAlgorithm("HTTPS");
            if (sni != null && !sni.isEmpty()) {
                p.setServerNames(java.util.Collections.singletonList(
                        new SNIHostName(sni)));
            }
            try {
                // API 29+; on API 24-28 this throws NoSuchMethodError.
                p.setApplicationProtocols(new String[]{"h2"});
            } catch (Throwable ignored) {}
            tls.setSSLParameters(p);
            tls.startHandshake();
            tls.close();
            return true;
        } catch (javax.net.ssl.SSLHandshakeException e) {
            try { raw.close(); } catch (Exception ignored) {}
            // Cert-name mismatch (fronting) = server reached, SNI
            // passed. Any other handshake failure = cut/blocked.
            for (Throwable t = e; t != null; t = t.getCause()) {
                if (t instanceof java.security.cert.CertificateException) {
                    return true;
                }
            }
            return false;
        } catch (Exception e) {
            try { raw.close(); } catch (Exception ignored) {}
            return false;
        }
    }

    /**
     * Cheap warm-cache canary (v4.6): one TCP connect to the warm
     * peer, no TLS, no data. Only meaningful for the H2 (TCP)
     * transport — H3/WG are UDP and a TCP answer says nothing
     * about them, so callers skip the canary there and trust the
     * warm stage's own short cap. A dead canary saves the whole
     * warm-stage budget; a live one proves reachability only,
     * never that traffic will pass (that is probeTunnel's job).
     */
    public static boolean canaryTcp(String peer, int timeoutMs) {
        if (!ScanPlan.isValidPeer(peer)) return false;
        String p = peer.trim();
        int colon = p.lastIndexOf(':');
        String host = p.substring(0, colon);
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        int port;
        try {
            port = Integer.parseInt(p.substring(colon + 1));
        } catch (NumberFormatException e) {
            return false;
        }
        try (Socket sock = new Socket()) {
            sock.connect(new InetSocketAddress(host, port), timeoutMs);
            return sock.isConnected();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Parallel probe with preference: wait up to prefWaitMs for an
     * earlier-listed name, else first success; null if none in capMs.
     * Empty-SNI (no SNI extension) tried last — best for Akamai
     * fronting in Iran per Lantern data, documented here.
     */
    public static String probe(String gateway, String[] names,
                               int capMs, int prefWaitMs) {
        List<String> all = new ArrayList<>();
        for (String n : names) all.add(n);
        all.add(""); // empty SNI last
        boolean[] done = new boolean[all.size()];
        boolean[] ok = new boolean[all.size()];
        AtomicReference<String> firstOk = new AtomicReference<>(null);
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            final int idx = i;
            Thread t = new Thread(() -> {
                boolean r = probeOne(gateway, all.get(idx), capMs);
                synchronized (done) {
                    done[idx] = true;
                    ok[idx] = r;
                    if (r) firstOk.compareAndSet(null, all.get(idx));
                    done.notifyAll();
                }
            });
            t.setDaemon(true);
            threads.add(t);
            t.start();
        }
        long deadline = System.currentTimeMillis() + capMs;
        long prefDeadline = System.currentTimeMillis() + prefWaitMs;
        synchronized (done) {
            while (System.currentTimeMillis() < deadline) {
                // earliest-listed success wins once all earlier are done
                for (int i = 0; i < all.size(); i++) {
                    if (ok[i]) return all.get(i);
                    if (!done[i]) break;
                }
                boolean allDone = true;
                for (boolean d : done) if (!d) { allDone = false; break; }
                if (allDone) break;
                if (firstOk.get() != null
                        && System.currentTimeMillis() >= prefDeadline) {
                    return firstOk.get();
                }
                try { done.wait(100); } catch (Exception ignored) {}
            }
        }
        return firstOk.get();
    }
}
