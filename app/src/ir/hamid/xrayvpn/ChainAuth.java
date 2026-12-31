package ir.hamid.xrayvpn;

import java.net.Authenticator;
import java.net.PasswordAuthentication;
import java.security.SecureRandom;

/**
 * Per-process credentials for the loopback SOCKS inbound
 * (ConfigBuilder.SOCKS_PORT, v4.5).
 *
 * Why: the SOCKS inbound used to be noauth. It binds 127.0.0.1 only,
 * so it was never reachable from the LAN, but any other app on the
 * phone could use it while the VPN ran and send traffic through the
 * user's tunnel (and exit IP). A random per-process user/pass closes
 * that: only this process knows the credentials, they are never
 * persisted, and they die with the process.
 *
 * Clients inside this process authenticate two ways:
 *  - raw SOCKS5 clients (NetUtil.httpsGet) offer method 0x02 and send
 *    user()/pass() in the RFC 1929 sub-negotiation;
 *  - HttpURLConnection SOCKS clients (NetUtil trace/speed,
 *    FirefoxAuth control plane) go through the process-wide
 *    Authenticator installed by installAuthenticator(), which answers
 *    ONLY SOCKS challenges for 127.0.0.1:ConfigBuilder.SOCKS_PORT —
 *    never HTTP proxy auth, never another host/port, so the
 *    credentials cannot leak to a remote server asking for auth.
 *
 * The loopback HTTP inbound (10809, Mozilla sign-in WebView) stays
 * noauth on purpose: Android WebView ProxyController cannot supply
 * proxy credentials, so adding accounts there would break sign-in.
 * See ConfigBuilder.
 */
public final class ChainAuth {

    private static String user;
    private static String pass;
    private static boolean authenticatorInstalled = false;

    private ChainAuth() {}

    private static synchronized void ensure() {
        if (user != null && pass != null) return;
        SecureRandom r = new SecureRandom();
        user = "hex" + hex(r, 6);   // 15 chars, < 255 SOCKS limit
        pass = hex(r, 24);          // 192-bit, 48 hex chars
    }

    private static String hex(SecureRandom r, int bytes) {
        byte[] b = new byte[bytes];
        r.nextBytes(b);
        StringBuilder sb = new StringBuilder(bytes * 2);
        for (byte v : b) sb.append(String.format("%02x", v & 0xFF));
        return sb.toString();
    }

    public static String user() {
        ensure();
        return user;
    }

    public static String pass() {
        ensure();
        return pass;
    }

    /**
     * Fresh credentials. Call only while the core is stopped (or
     * before building its config): a running core still expects the
     * old pair, so rotating mid-session would lock our own clients
     * out until the core restarts with the new config.
     */
    public static synchronized void rotate() {
        user = null;
        pass = null;
        ensure();
    }

    /** Alias used by the service when (re)starting the core. */
    public static void regenerate() {
        rotate();
    }

    // Thread-scoped override for HttpURLConnection SOCKS clients
    // that were handed explicit credentials (NetUtil.trace with
    // user/pass): the Authenticator callback runs on the thread
    // making the connection, so it can answer with these instead
    // of the process pair. Still loopback-SOCKS-only.
    private static final ThreadLocal<String[]> THREAD_CREDS =
            new ThreadLocal<>();

    public static void setThreadCredentials(String user, String pass) {
        if (user == null || user.isEmpty()) THREAD_CREDS.remove();
        else THREAD_CREDS.set(new String[]{user, pass == null ? "" : pass});
    }

    public static void clearThreadCredentials() {
        THREAD_CREDS.remove();
    }

    /**
     * Install the scoped Authenticator described above. Idempotent;
     * called from App.onCreate and defensively from ConfigBuilder so
     * no config is ever built with auth that our own
     * HttpURLConnection clients cannot answer.
     */
    public static synchronized void installAuthenticator() {
        if (authenticatorInstalled) return;
        authenticatorInstalled = true;
        Authenticator.setDefault(new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                String protocol = getRequestingProtocol();
                String host = getRequestingHost();
                boolean socks = protocol != null
                        && protocol.toLowerCase(java.util.Locale.US)
                                .contains("socks");
                boolean loopback = "127.0.0.1".equals(host)
                        || "localhost".equals(host) || "::1".equals(host);
                if (socks && loopback
                        && getRequestingPort() == ConfigBuilder.SOCKS_PORT) {
                    String[] tc = THREAD_CREDS.get();
                    if (tc != null) {
                        return new PasswordAuthentication(
                                tc[0], tc[1].toCharArray());
                    }
                    return new PasswordAuthentication(
                            user(), pass().toCharArray());
                }
                return null;
            }
        });
    }
}
