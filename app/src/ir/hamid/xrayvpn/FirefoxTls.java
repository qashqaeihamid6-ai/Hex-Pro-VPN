package ir.hamid.xrayvpn;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * TLS trust for the Firefox/Fastly data plane.
 *
 * Field diag (v3.3, Redmi Note 7 / Android 10): login, token and
 * Guardian OK, probe 8/8, then both H2 and H1 CONNECT died in the
 * handshake with "CertPathValidatorException: Trust anchor not
 * found" on rjtf770.m1.fastly-masque.net:2499.
 *
 * Cause: every server in Mozilla's vpn-serverlist is
 * *.m1.fastly-masque.net, whose leaf (SAN *.m1.fastly-masque.net)
 * is issued by "GlobalSign GCC E46 OV TLS CA 2025" chaining to the
 * new "GlobalSign Root E46". That root is in Mozilla's NSS store
 * (so Firefox itself connects) and in recent OS stores, but not in
 * older Android system stores, so the platform default trust
 * manager alone rejects the chain on those phones.
 *
 * Fix: composite trust manager = platform system roots OR the
 * bundled GlobalSign roots E46 + R46 (roots only as trust
 * anchors; the intermediate arrives in the server chain, as
 * Fastly sends it). The bundled certificates are the public CA
 * certificates published by GlobalSign itself
 * (secure.globalsign.com/cacert/roote46.crt and rootr46.crt),
 * verified against Certificate Transparency records for
 * *.m1.fastly-masque.net. Same approach arman uses (extra roots
 * alongside system roots); foxhole gets E46 from Node's bundled
 * Mozilla store instead. This is NOT trust-all: chain building,
 * expiry and (in FirefoxProxy) HTTPS endpoint identification /
 * hostname verification all still apply; a certificate for any
 * other name or from any other CA is still rejected unless the
 * system store trusts it.
 */
public final class FirefoxTls {

    private FirefoxTls() {}

    // GlobalSign Root E46 (self-signed, 2019-2046)
    // SHA-256 CB:B9:C4:4D:84:B8:04:3E:10:50:EA:31:A6:9F:51:49:
    //         55:D7:BF:D2:E2:C6:B4:93:01:01:9A:D6:1D:9F:50:58
    static final String ROOT_E46_PEM =
            "-----BEGIN CERTIFICATE-----\n" +
            "MIICCzCCAZGgAwIBAgISEdK7ujNu1LzmJGjFDYQdmOhDMAoGCCqGSM49BAMDMEYx\n" +
            "CzAJBgNVBAYTAkJFMRkwFwYDVQQKExBHbG9iYWxTaWduIG52LXNhMRwwGgYDVQQD\n" +
            "ExNHbG9iYWxTaWduIFJvb3QgRTQ2MB4XDTE5MDMyMDAwMDAwMFoXDTQ2MDMyMDAw\n" +
            "MDAwMFowRjELMAkGA1UEBhMCQkUxGTAXBgNVBAoTEEdsb2JhbFNpZ24gbnYtc2Ex\n" +
            "HDAaBgNVBAMTE0dsb2JhbFNpZ24gUm9vdCBFNDYwdjAQBgcqhkjOPQIBBgUrgQQA\n" +
            "IgNiAAScDrHPt+ieUnd1NPqlRqetMhkytAepJ8qUuwzSChDH2omwlwxwEwkBjtjq\n" +
            "R+q+soArzfwoDdusvKSGN+1wCAB16pMLey5SnCNoIwZD7JIvU4Tb+0cUB+hflGdd\n" +
            "yXqBPCCjQjBAMA4GA1UdDwEB/wQEAwIBhjAPBgNVHRMBAf8EBTADAQH/MB0GA1Ud\n" +
            "DgQWBBQxCpCPtsad0kRLgLWi5h+xEk8blTAKBggqhkjOPQQDAwNoADBlAjEA31SQ\n" +
            "7Zvvi5QCkxeCmb6zniz2C5GMn0oUsfZkvLtoURMMA/cVi4RguYv/Uo7njLwcAjA8\n" +
            "+RHUjE7AwWHCFUyqqx0LMV87HOIAl0Qx5v5zli/altP+CAezNIm8BZ/3Hobui3A=\n" +
            "-----END CERTIFICATE-----\n";

    // GlobalSign Root R46 (RSA sibling root, 2019-2046), in case
    // Fastly serves an RSA chain; same provenance as E46 above.
    // SHA-256 4F:A3:12:6D:8D:3A:11:D1:C4:85:5A:4F:80:7C:BA:D6:
    //         CF:91:9D:3A:5A:88:B0:3B:EA:2C:63:72:D9:3C:40:C9
    static final String ROOT_R46_PEM =
            "-----BEGIN CERTIFICATE-----\n" +
            "MIIFWjCCA0KgAwIBAgISEdK7udcjGJ5AXwqdLdDfJWfRMA0GCSqGSIb3DQEBDAUA\n" +
            "MEYxCzAJBgNVBAYTAkJFMRkwFwYDVQQKExBHbG9iYWxTaWduIG52LXNhMRwwGgYD\n" +
            "VQQDExNHbG9iYWxTaWduIFJvb3QgUjQ2MB4XDTE5MDMyMDAwMDAwMFoXDTQ2MDMy\n" +
            "MDAwMDAwMFowRjELMAkGA1UEBhMCQkUxGTAXBgNVBAoTEEdsb2JhbFNpZ24gbnYt\n" +
            "c2ExHDAaBgNVBAMTE0dsb2JhbFNpZ24gUm9vdCBSNDYwggIiMA0GCSqGSIb3DQEB\n" +
            "AQUAA4ICDwAwggIKAoICAQCsrHQy6LNl5brtQyYdpokNRbopiLKkHWPd08EsCVeJ\n" +
            "OaFV6Wc0dwxu5FUdUiXSE2te4R2pt32JMl8Nnp8semNgQB+msLZ4j5lUlghYruQG\n" +
            "vGIFAha/r6gjA7aUD7xubMLL1aa7DOn2wQL7Id5m3RerdELv8HQvJfTqa1VbkNud\n" +
            "316HCkD7rRlr+/fKYIje2sGP1q7Vf9Q8g+7XFkyDRTNrJ9CG0Bwta/OrffGFqfUo\n" +
            "0q3v84RLHIf8E6M6cqJaESvWJ3En7YEtbWaBkoe0G1h6zD8K+kZPTXhc+CtI4wSE\n" +
            "y132tGqzZfxCnlEmIyDLPRT5ge1lFgBPGmSXZgjPjHvjK8Cd+RTyG/FWaha/LIWF\n" +
            "zXg4mutCagI0GIMXTpRW+LaCtfOW3T3zvn8gdz57GSNrLNRyc0NXfeD412lPFzYE\n" +
            "+cCQYDdF3uYM2HSNrpyibXRdQr4G9dlkbgIQrImwTDsHTUB+JMWKmIJ5jqSngiCN\n" +
            "I/onccnfxkF0oE32kRbcRoxfKWMxWXEM2G/CtjJ9++ZdU6Z+Ffy7dXxd7Pj2Fxzs\n" +
            "x2sZy/N78CsHpdlseVR2bJ0cpm4O6XkMqCNqo98bMDGfsVR7/mrLZqrcZdCinkqa\n" +
            "ByFrgY/bxFn63iLABJzjqls2k+g9vXqhnQt2sQvHnf3PmKgGwvgqo6GDoLclcqUC\n" +
            "4wIDAQABo0IwQDAOBgNVHQ8BAf8EBAMCAYYwDwYDVR0TAQH/BAUwAwEB/zAdBgNV\n" +
            "HQ4EFgQUA1yrc4GHqMywptWU4jaWSf8FmSwwDQYJKoZIhvcNAQEMBQADggIBAHx4\n" +
            "7PYCLLtbfpIrXTncvtgdokIzTfnvpCo7RGkerNlFo048p9gkUbJUHJNOxO97k4Vg\n" +
            "JuoJSOD1u8fpaNK7ajFxzHmuEajwmf3lH7wvqMxX63bEIaZHU1VNaL8FpO7XJqti\n" +
            "2kM3S+LGteWygxk6x9PbTZ4IevPuzz5i+6zoYMzRx6Fcg0XERczzF2sUyQQCPtIk\n" +
            "pnnpHs6i58FZFZ8d4kuaPp92CC1r2LpXFNqD6v6MVenQTqnMdzGxRBF6XLE+0xRF\n" +
            "FRhiJBPSy03OXIPBNvIQtQ6IbbjhVp+J3pZmOUdkLG5NrmJ7v2B0GbhWrJKsFjLt\n" +
            "rWhV/pi60zTe9Mlhww6G9kuEYO4Ne7UyWHmRVSyBQ7N0H3qqJZ4d16GLuc1CLgSk\n" +
            "ZoNNiTW2bKg2SnkheCLQQrzRQDGQob4Ez8pn7fXwgNNgyYMqIgXQBztSvwyeqiv5\n" +
            "u+YfjyW6hY0XHgL+XVAEV8/+LbzvXMAaq7afJMbfc2hIkCwU9D9SGuTSyxTDYWnP\n" +
            "4vkYxboznxSjBF25cfe1lNj2M8FawTSLfJvdkzrnE6JwYZ+vj+vYxXX4M2bUdGc6\n" +
            "N3ec592kD3ZDZopD8p/7DEJ4Y9HiD2971KE9dJeFt0g5QdYg/NA6s/rob8SKunE3\n" +
            "vouXsXgxT7PntgMTzlSdriVZzH81Xwj3QEUxeCp6\n" +
            "-----END CERTIFICATE-----\n";
    public static List<X509Certificate> bundledCas() throws Exception {
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        List<X509Certificate> out = new ArrayList<>();
        for (String pem : new String[]{ROOT_E46_PEM, ROOT_R46_PEM}) {
            out.add((X509Certificate) cf.generateCertificate(
                    new ByteArrayInputStream(
                            pem.getBytes(StandardCharsets.UTF_8))));
        }
        return out;
    }

    public static String sha256Hex(X509Certificate cert) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(cert.getEncoded());
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static X509TrustManager trustManagerFor(KeyStore ks)
            throws Exception {
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(
                TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);
        for (TrustManager tm : tmf.getTrustManagers()) {
            if (tm instanceof X509TrustManager) {
                return (X509TrustManager) tm;
            }
        }
        throw new IllegalStateException("no X509TrustManager");
    }

    /** System roots OR bundled GlobalSign E46 chain. */
    public static X509TrustManager compositeTrustManager() throws Exception {
        final X509TrustManager system = trustManagerFor(null);
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        int i = 0;
        for (X509Certificate ca : bundledCas()) {
            ks.setCertificateEntry("globalsign-e46-" + (i++), ca);
        }
        final X509TrustManager bundled = trustManagerFor(ks);
        return new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain,
                                           String authType)
                    throws CertificateException {
                system.checkClientTrusted(chain, authType);
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain,
                                           String authType)
                    throws CertificateException {
                try {
                    system.checkServerTrusted(chain, authType);
                } catch (CertificateException systemFailure) {
                    // Older Android stores lack GlobalSign Root E46;
                    // accept only if the bundled E46 chain validates.
                    bundled.checkServerTrusted(chain, authType);
                }
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                X509Certificate[] a = system.getAcceptedIssuers();
                X509Certificate[] b = bundled.getAcceptedIssuers();
                X509Certificate[] all =
                        new X509Certificate[a.length + b.length];
                System.arraycopy(a, 0, all, 0, a.length);
                System.arraycopy(b, 0, all, a.length, b.length);
                return all;
            }
        };
    }

    private static volatile SSLSocketFactory cached;

    public static SSLSocketFactory socketFactory() throws Exception {
        SSLSocketFactory f = cached;
        if (f == null) {
            synchronized (FirefoxTls.class) {
                if (cached == null) {
                    SSLContext ctx = SSLContext.getInstance("TLS");
                    ctx.init(null,
                            new TrustManager[]{compositeTrustManager()},
                            null);
                    cached = ctx.getSocketFactory();
                }
                f = cached;
            }
        }
        return f;
    }
}
