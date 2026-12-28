package ir.hamid.xrayvpn;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Local SOCKS5 (CONNECT) -> Fastly HTTP CONNECT over TLS (HTTP/1.1,
 * ALPN http/1.1) with Guardian ProxyPass as Proxy-Authorization
 * Bearer — the data plane Firefox/foxhole use. Chained into TUN via
 * ConfigBuilder.buildSocksChainConfig like Aether modes.
 * Service limits: TCP ports 80/443/8080/8443 mainly; UDP rejected.
 */
public final class FirefoxProxy {

    public interface PassProvider {
        String passToken() throws Exception;
        void passRefused(String token);
    }

    private final FirefoxServers.Server server;
    private final PassProvider passes;
    private ServerSocket listener;
    private ExecutorService pool;
    private volatile boolean running = false;
    public volatile int port = 0;
    /** Last upstream CONNECT outcome for diagnostics (no credentials). */
    public volatile String lastConnect = "";

    public FirefoxProxy(FirefoxServers.Server server, PassProvider passes) {
        this.server = server;
        this.passes = passes;
    }

    public synchronized int start() throws Exception {
        listener = new ServerSocket(0, 128, InetAddress.getByName("127.0.0.1"));
        port = listener.getLocalPort();
        pool = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "firefox-proxy");
            t.setDaemon(true);
            return t;
        });
        running = true;
        Thread accept = new Thread(this::acceptLoop, "firefox-accept");
        accept.setDaemon(true);
        accept.start();
        return port;
    }

    public synchronized void stop() {
        running = false;
        try { if (listener != null) listener.close(); } catch (Exception ignored) {}
        if (pool != null) pool.shutdownNow();
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket client = listener.accept();
                pool.execute(() -> handle(client));
            } catch (Exception e) {
                if (!running) return;
            }
        }
    }

    private void handle(Socket client) {
        Socket upstream = null;
        try {
            client.setSoTimeout(30000);
            InputStream in = client.getInputStream();
            OutputStream out = client.getOutputStream();
            byte[] hello = readN(in, 2);
            if (hello == null || hello[0] != 5) { client.close(); return; }
            readN(in, hello[1] & 0xFF);
            out.write(new byte[]{5, 0});
            out.flush();
            byte[] head = readN(in, 4);
            if (head == null || head[0] != 5) { client.close(); return; }
            if (head[1] != 1) { // CONNECT only; UDP ASSOCIATE rejected
                out.write(new byte[]{5, 7, 0, 1, 0, 0, 0, 0, 0, 0});
                client.close();
                return;
            }
            String host;
            int atyp = head[3] & 0xFF;
            if (atyp == 1) {
                byte[] a = readN(in, 4);
                host = (a[0] & 0xFF) + "." + (a[1] & 0xFF) + "."
                        + (a[2] & 0xFF) + "." + (a[3] & 0xFF);
            } else if (atyp == 3) {
                byte[] len = readN(in, 1);
                host = new String(readN(in, len[0] & 0xFF), StandardCharsets.UTF_8);
            } else if (atyp == 4) {
                byte[] a = readN(in, 16);
                host = "[" + InetAddress.getByAddress(a).getHostAddress() + "]";
            } else {
                client.close();
                return;
            }
            byte[] pb = readN(in, 2);
            int targetPort = ((pb[0] & 0xFF) << 8) | (pb[1] & 0xFF);

            upstream = dialUpstream(host, targetPort);
            if (upstream == null) {
                out.write(new byte[]{5, 1, 0, 1, 0, 0, 0, 0, 0, 0});
                client.close();
                return;
            }
            out.write(new byte[]{5, 0, 0, 1, 0, 0, 0, 0, 0, 0});
            out.flush();
            client.setSoTimeout(0);
            upstream.setSoTimeout(0);
            final Socket up = upstream;
            Thread a = new Thread(() -> relay(client, up));
            a.setDaemon(true);
            a.start();
            relay(up, client);
        } catch (Exception e) {
            try { client.close(); } catch (Exception ignored) {}
            try { if (upstream != null) upstream.close(); } catch (Exception ignored) {}
        }
    }

    public static int parseStatus(String head) {
        if (head == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("HTTP/[0-9.]+ (\\d{3})").matcher(head);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** TLS to Fastly + CONNECT; retry refused pass, then port 443. */
    private Socket dialUpstream(String host, int targetPort) throws Exception {
        int[] ports = server.port == 443 ? new int[]{443}
                : new int[]{server.port, 443};
        for (int upPort : ports) {
          for (int attempt = 0; attempt < 2; attempt++) {
            String token = passes.passToken();
            Socket raw = new Socket();
            try {
            raw.connect(new InetSocketAddress(server.hostname, upPort), 10000);
            raw.setSoTimeout(15000);
            SSLSocketFactory f = (SSLSocketFactory) SSLSocketFactory.getDefault();
            SSLSocket tls = (SSLSocket) f.createSocket(raw, server.hostname,
                    upPort, true);
            SSLParameters params = tls.getSSLParameters();
            params.setServerNames(java.util.Collections.singletonList(
                    new SNIHostName(server.hostname)));
            try {
                params.setApplicationProtocols(new String[]{"http/1.1"});
            } catch (Exception ignored) {}
            tls.setSSLParameters(params);
            tls.startHandshake();
            String authority = host + ":" + targetPort;
            String req = "CONNECT " + authority + " HTTP/1.1\r\nHost: " + authority
                    + "\r\nProxy-Authorization: Bearer " + token + "\r\n\r\n";
            OutputStream o = tls.getOutputStream();
            o.write(req.getBytes(StandardCharsets.UTF_8));
            o.flush();
            String respHead = readHead(tls.getInputStream());
            int status = parseStatus(respHead);
            lastConnect = server.hostname + ":" + upPort + " CONNECT "
                    + (status > 0 ? status : "no-response");
            if (status == 200) return tls;
            try { tls.close(); } catch (Exception ignored) {}
            if (status == 401 && attempt == 0) {
                passes.passRefused(token);
                continue;
            }
            break; // try next port
            } catch (Exception e) {
                lastConnect = server.hostname + ":" + upPort + " "
                        + e.getClass().getSimpleName()
                        + (e.getMessage() == null ? "" : " " + e.getMessage());
                try { raw.close(); } catch (Exception ignored) {}
                break;
            }
          }
        }
        return null;
    }

    private static void relay(Socket from, Socket to) {
        try {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (Exception ignored) {
        } finally {
            try { to.shutdownOutput(); } catch (Exception ignored) {}
            try { from.close(); } catch (Exception ignored) {}
        }
    }

    static byte[] readN(InputStream in, int n) throws Exception {
        byte[] buf = new byte[n];
        int done = 0;
        while (done < n) {
            int r = in.read(buf, done, n - done);
            if (r < 0) return null;
            done += r;
        }
        return buf;
    }

    static String readHead(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int matched = 0;
        int b;
        while ((b = in.read()) >= 0) {
            buf.write(b);
            if (buf.size() > 16384) break;
            if ((matched == 0 && b == '\r') || (matched == 1 && b == '\n')
                    || (matched == 2 && b == '\r')) {
                matched++;
            } else if (matched == 3 && b == '\n') {
                break;
            } else {
                matched = b == '\r' ? 1 : 0;
            }
        }
        return buf.size() == 0 ? null : buf.toString("UTF-8");
    }
}
