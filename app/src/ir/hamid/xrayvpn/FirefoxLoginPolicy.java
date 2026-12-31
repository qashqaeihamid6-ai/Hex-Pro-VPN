package ir.hamid.xrayvpn;

import java.util.Locale;

/**
 * Navigation / bridge policy for the Mozilla sign-in WebView (v4.3).
 * Pure Java (no android.net.Uri) so every rule is JVM-testable.
 *
 * Rules:
 *  - Main-frame navigation: HTTPS only, Mozilla-owned hosts, plus
 *    accounts.google.com so Mozilla's "Continue with Google" OAuth
 *    flow can actually start (v3.4 confined navigation to Mozilla
 *    domains only, which silently swallowed the Google button).
 *  - The WebChannel JS bridge is injected and accepted ONLY on the
 *    exact https://accounts.firefox.com origin. While a Google page
 *    is the main frame the bridge object is removed from the WebView
 *    entirely (see FirefoxLoginActivity), so no Google page can see
 *    or call it.
 *  - Google may still refuse OAuth inside an embedded WebView
 *    (Error 403: disallowed_useragent, Google's secure-browser
 *    policy since 2021). looksLikeGoogleBlock() detects that page so
 *    the UI can offer the honest fallback (system browser + paste
 *    token / email sign-in) instead of a dead end.
 */
public final class FirefoxLoginPolicy {

    private FirefoxLoginPolicy() {}

    /** Lower-cased scheme of a URL, or "" when it has none. */
    public static String schemeOf(String url) {
        if (url == null) return "";
        int i = url.indexOf("://");
        if (i <= 0) return "";
        return url.substring(0, i).toLowerCase(Locale.US);
    }

    /**
     * Lower-cased host of a URL, or "" when unparseable. Handles
     * userinfo (https://accounts.firefox.com@evil.example -> the
     * real host evil.example), ports and IPv6 literals.
     */
    public static String hostOf(String url) {
        if (url == null) return "";
        int i = url.indexOf("://");
        if (i < 0) return "";
        String rest = url.substring(i + 3);
        int end = rest.length();
        for (char c : new char[]{'/', '?', '#'}) {
            int j = rest.indexOf(c);
            if (j >= 0 && j < end) end = j;
        }
        String authority = rest.substring(0, end);
        int at = authority.lastIndexOf('@');
        if (at >= 0) authority = authority.substring(at + 1);
        if (authority.startsWith("[")) {
            int close = authority.indexOf(']');
            return close > 0
                    ? authority.substring(1, close).toLowerCase(Locale.US)
                    : "";
        }
        int colon = authority.indexOf(':');
        if (colon >= 0) authority = authority.substring(0, colon);
        return authority.toLowerCase(Locale.US);
    }

    /** Mozilla-owned domains the sign-in flow may navigate to. */
    public static boolean isMozillaHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.US);
        return h.equals("firefox.com") || h.endsWith(".firefox.com")
                || h.equals("mozilla.org") || h.endsWith(".mozilla.org")
                || h.equals("mozilla.com") || h.endsWith(".mozilla.com");
    }

    /**
     * Google host allowed for the OAuth leg only. Exact host, no
     * subdomains: accounts.google.com.evil.example and
     * evil.accounts.google.com are both refused.
     */
    public static boolean isGoogleOAuthHost(String host) {
        return host != null
                && "accounts.google.com".equals(host.toLowerCase(Locale.US));
    }

    /** Exact origin allowed to hand us a session token. */
    public static boolean isAccountsOrigin(String url) {
        return "https".equals(schemeOf(url))
                && "accounts.firefox.com".equals(hostOf(url));
    }

    /** Exact Guardian origin (vpn.mozilla.org), enrollment leg. */
    public static boolean isGuardianOrigin(String url) {
        return "https".equals(schemeOf(url))
                && "vpn.mozilla.org".equals(hostOf(url));
    }

    /** True while the Google OAuth page is the main frame. */
    public static boolean isGoogleOAuthUrl(String url) {
        return "https".equals(schemeOf(url))
                && isGoogleOAuthHost(hostOf(url));
    }

    /**
     * Main-frame navigation policy: about:blank, or HTTPS to a
     * Mozilla host or the Google OAuth host. Everything else
     * (plain HTTP, look-alike hosts, other providers) is blocked.
     */
    public static boolean navigationAllowed(String url) {
        if (url == null) return false;
        if ("about:blank".equals(url)) return true;
        if (!"https".equals(schemeOf(url))) return false;
        String host = hostOf(url);
        return isMozillaHost(host) || isGoogleOAuthHost(host);
    }

    /** Bridge JS may be injected / accepted only on accounts origin. */
    public static boolean bridgeAllowed(String url) {
        return isAccountsOrigin(url);
    }

    /**
     * True when a finished Google page is Google's embedded-WebView
     * refusal (disallowed_useragent). Checked against the URL and a
     * short visible-text sample; either signal is enough.
     */
    public static boolean looksLikeGoogleBlock(String url, String text) {
        if (!isGoogleOAuthUrl(url)) return false;
        String u = url.toLowerCase(Locale.US);
        if (u.contains("disallowed_useragent")) return true;
        if (text == null) return false;
        String t = text.toLowerCase(Locale.US);
        return t.contains("disallowed_useragent")
                || t.contains("secure browsers policy")
                || t.contains("secure browser policy")
                || t.contains("this browser or app may not be secure");
    }
}
