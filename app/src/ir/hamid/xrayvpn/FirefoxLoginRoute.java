package ir.hamid.xrayvpn;

/**
 * How Mozilla sign-in traffic should leave the phone (v4.4).
 *
 * Root cause of "create a Mozilla account says turn on a VPN":
 * Mozilla's IP Protection is region-gated (Iran is not a supported
 * region), and this app is excluded from its own TUN so the cores'
 * sockets do not loop — so the sign-in WebView always presented
 * the phone's real (Iranian) IP, even while an engine was
 * connected. Arman VPN (ideas only, GPL — no code copied) avoids
 * this by carrying sign-in over its upstream leg; we do the same
 * with our own already-connected engine: the WebView is pointed
 * at a loopback HTTP inbound of the running Xray chain, so
 * Mozilla sees the engine's exit country instead. (v4.7's
 * internal Psiphon-DE sign-in route was removed in v4.8 at the
 * owner's request; sign-in is back to this v4.4/v4.6 behavior,
 * and the real 403 cause — the account was never enrolled with
 * Guardian — is fixed by enrollment in FirefoxLoginActivity.)
 *
 * Pure decision logic, JVM-tested like FirefoxLoginPolicy.
 */
public final class FirefoxLoginRoute {

    /** Route sign-in through the connected engine's local proxy. */
    public static final int PROXIED = 1;
    /** No engine up: offer one-tap smart connect first. */
    public static final int NEEDS_ENGINE = 2;
    /**
     * Engine up but this WebView cannot take a proxy override
     * (old WebView provider): load directly and say so honestly —
     * Mozilla may still region-block account creation.
     */
    public static final int DIRECT_UNSUPPORTED = 3;

    private FirefoxLoginRoute() {}

    public static int decide(boolean engineRunning,
                             boolean localProxyListening,
                             boolean proxyOverrideSupported) {
        if (!engineRunning || !localProxyListening) return NEEDS_ENGINE;
        return proxyOverrideSupported ? PROXIED : DIRECT_UNSUPPORTED;
    }

    /** Loopback HTTP proxy rule for ProxyConfig. */
    public static String proxyRule() {
        return "127.0.0.1:" + ConfigBuilder.HTTP_PORT;
    }
}
