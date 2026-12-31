package ir.hamid.xrayvpn;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Local SOCKS5 (CONNECT) -> Fastly HTTP CONNECT over TLS with Guardian
 * ProxyPass as Proxy-Authorization Bearer — the data plane
 * Firefox/foxhole use. Chained into TUN via
 * ConfigBuilder.buildSocksChainConfig like Aether modes.
 * Service limits: TCP ports 80/443/8080/8443 mainly; UDP rejected.
 *
 * v3.3 CONNECT fix (field: login/token/guardian OK, probe 8/12, then
 * exit failed with "CONNECT 405" — that 405 came from the port-443
 * fallback and overwrote the real port-2499 result):
 *  - HTTP/2 CONNECT is tried FIRST on the server's own port (2499),
 *    then HTTP/1.1 CONNECT on the same port (arman/foxhole default
 *    is H2; some Fastly edges refuse H1 CONNECT with 405).
 *  - Every attempt is recorded (host:port, protocol, status/error)
 *    in lastConnect; a later fallback never overwrites the primary
 *    2499 result.
 *  - Port 443 is only a last resort when 2499 failed at transport
 *    level (no HTTP status at all); an HTTP refusal on 2499 is the
 *    real answer and is reported as-is.
 *  - Firefox User-Agent + Proxy-Authorization: Bearer on both.
 * No new dependencies (libs/ has no HTTP/2 client): the H2 client
 * below is a minimal RFC 7540/7541 implementation — one CONNECT
 * stream per TLS connection, HPACK decode (incl. Huffman) for the
 * response, DATA framing with flow control for the tunnel.
 */
public final class FirefoxProxy {

    public interface PassProvider {
        String passToken() throws Exception;
        void passRefused(String token);
    }

    public static final String USER_AGENT =
            "Mozilla/5.0 (Android 14; Mobile; rv:140.0) Gecko/140.0 Firefox/140.0";

    private final FirefoxServers.Server server;
    private final PassProvider passes;
    private ServerSocket listener;
    private ExecutorService pool;
    private volatile boolean running = false;
    public volatile int port = 0;
    /** All upstream CONNECT attempts of the last dial, in order,
     *  e.g. "host:2499 h2 CONNECT 405 · host:2499 h1 CONNECT 200".
     *  No credentials. The primary (server-port) result is first and
     *  is never overwritten by a fallback. */
    public volatile String lastConnect = "";
    public volatile String lastConnectAttempts = "";
    /** First attempt on the server's own port (2499) alone. */
    public volatile String primaryConnect = "";
    public volatile int primaryConnectStatus = 0;
    /** Hard caps: at most this many tunnels relaying at once, plus
     *  this many accepted sockets waiting for a worker. Each tunnel
     *  also uses one extra relay thread (client -> upstream). */
    static final int MAX_WORKERS = 64;
    static final int MAX_QUEUED = 128;
    /** After one relay direction ends (half-close), the other gets
     *  this long to finish before both sockets are force-closed,
     *  so a peer that never closes cannot leak the thread/socket. */
    static final long HALF_CLOSE_GRACE_MS = 30000;
    private final Set<Object> active =
            Collections.newSetFromMap(new ConcurrentHashMap<Object, Boolean>());

    public FirefoxProxy(FirefoxServers.Server server, PassProvider passes) {
        this.server = server;
        this.passes = passes;
    }

    public synchronized int start() throws Exception {
        listener = new ServerSocket(0, 128, InetAddress.getByName("127.0.0.1"));
        port = listener.getLocalPort();
        // Bounded pool (v4.5): a cached pool let a local app (or a
        // page opening hundreds of sockets through the TUN) spawn
        // unbounded relay threads. core == max so threads are
        // created on demand up to the cap instead of queueing
        // behind a small core; idle threads time out. Excess
        // connections are rejected in acceptLoop and closed there.
        ThreadPoolExecutor bounded = new ThreadPoolExecutor(
                MAX_WORKERS, MAX_WORKERS, 60, TimeUnit.SECONDS,
                new ArrayBlockingQueue<Runnable>(MAX_QUEUED),
                r -> {
                    Thread t = new Thread(r, "firefox-proxy");
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.AbortPolicy());
        bounded.allowCoreThreadTimeOut(true);
        pool = bounded;
        running = true;
        Thread accept = new Thread(this::acceptLoop, "firefox-accept");
        accept.setDaemon(true);
        accept.start();
        return port;
    }

    public synchronized void stop() {
        running = false;
        try { if (listener != null) listener.close(); } catch (Exception ignored) {}
        listener = null;
        if (pool != null) pool.shutdownNow();
        pool = null;
        // Close live tunnels too: shutdownNow alone leaves relay
        // threads blocked on socket reads after a user cancel.
        for (Object o : active) {
            try {
                if (o instanceof Socket) ((Socket) o).close();
                else if (o instanceof Upstream) ((Upstream) o).close();
            } catch (Exception ignored) {}
        }
        active.clear();
    }

    private void acceptLoop() {
        while (running) {
            Socket client = null;
            try {
                client = listener.accept();
                final Socket accepted = client;
                pool.execute(() -> handle(accepted));
            } catch (RejectedExecutionException rejected) {
                // Pool + queue full (or stopping): refuse this one
                // connection gracefully instead of queueing sockets
                // without bound. The client sees a closed SOCKS
                // connection and can retry.
                try { if (client != null) client.close(); }
                catch (Exception ignored) {}
                if (!running) return;
            } catch (Exception e) {
                try { if (client != null) client.close(); }
                catch (Exception ignored) {}
                if (!running) return;
            }
        }
    }

    /**
     * SOCKS5 username/password sub-negotiation (RFC 1929) against
     * the per-connect ChainAuth credentials. The greeting must offer
     * method 0x02; no-auth (0x00) is never accepted, so another local
     * app cannot use this proxy (and the user's Guardian quota)
     * just by finding the loopback port. Fails closed when ChainAuth
     * has no credentials. Constant-time comparison; credentials are
     * never logged.
     */
    private boolean authenticate(InputStream in, OutputStream out,
                                 byte[] methods) throws Exception {
        boolean offered = false;
        for (byte m : methods) if (m == 2) offered = true;
        String user = ChainAuth.user();
        String pass = ChainAuth.pass();
        if (!offered || user == null || user.isEmpty()
                || pass == null || pass.isEmpty()) {
            out.write(new byte[]{5, (byte) 0xFF});
            out.flush();
            return false;
        }
        out.write(new byte[]{5, 2});
        out.flush();
        byte[] head = readN(in, 2); // version, ulen
        if (head == null || head[0] != 1 || head[1] == 0) return false;
        byte[] userBytes = readN(in, head[1] & 0xFF);
        byte[] plen = readN(in, 1);
        if (userBytes == null || plen == null || plen[0] == 0) return false;
        byte[] passBytes = readN(in, plen[0] & 0xFF);
        if (passBytes == null) return false;
        boolean ok = MessageDigest.isEqual(userBytes,
                        user.getBytes(StandardCharsets.UTF_8))
                & MessageDigest.isEqual(passBytes,
                        pass.getBytes(StandardCharsets.UTF_8));
        out.write(new byte[]{1, (byte) (ok ? 0 : 1)});
        out.flush();
        return ok;
    }

    /**
     * One tunnel's two relay directions, reference-counted. Each
     * direction releases its reference when it ends; the last one
     * closes BOTH sockets explicitly. The first direction to end
     * also arms a grace timer (on its own exiting thread): if the
     * peer half-closed and then never finishes, both sockets are
     * force-closed after HALF_CLOSE_GRACE_MS instead of leaking a
     * blocked relay thread + sockets forever. stop() closing the
     * active sockets unblocks both directions immediately.
     */
    private static final class Tunnel {
        private final Socket client;
        private final Upstream upstream;
        private final AtomicInteger refs = new AtomicInteger(2);
        private final AtomicBoolean closed = new AtomicBoolean(false);

        Tunnel(Socket client, Upstream upstream) {
            this.client = client;
            this.upstream = upstream;
        }

        void release(boolean armGraceTimer) {
            int left = refs.decrementAndGet();
            if (left <= 0) {
                closeBoth();
                return;
            }
            if (armGraceTimer && !closed.get()) {
                try {
                    Thread.sleep(HALF_CLOSE_GRACE_MS);
                } catch (InterruptedException ignored) {
                }
                closeBoth();
            }
        }

        void closeBoth() {
            if (!closed.compareAndSet(false, true)) return;
            try { client.close(); } catch (Exception ignored) {}
            try { upstream.close(); } catch (Exception ignored) {}
        }
    }

    private void handle(Socket client) {
        Upstream upstream = null;
        Tunnel tunnel = null;
        active.add(client);
        try {
            client.setSoTimeout(30000);
            InputStream in = client.getInputStream();
            OutputStream out = client.getOutputStream();
            byte[] hello = readN(in, 2);
            if (hello == null || hello[0] != 5) return;
            byte[] methods = readN(in, hello[1] & 0xFF);
            if (methods == null) return;
            if (!authenticate(in, out, methods)) return;
            byte[] head = readN(in, 4);
            if (head == null || head[0] != 5) return;
            if (head[1] != 1) { // CONNECT only; UDP ASSOCIATE rejected
                out.write(new byte[]{5, 7, 0, 1, 0, 0, 0, 0, 0, 0});
                out.flush();
                return;
            }
            String host;
            int atyp = head[3] & 0xFF;
            if (atyp == 1) {
                byte[] a = readN(in, 4);
                if (a == null) return;
                host = (a[0] & 0xFF) + "." + (a[1] & 0xFF) + "."
                        + (a[2] & 0xFF) + "." + (a[3] & 0xFF);
            } else if (atyp == 3) {
                byte[] len = readN(in, 1);
                if (len == null) return;
                byte[] hb = readN(in, len[0] & 0xFF);
                if (hb == null) return;
                host = new String(hb, StandardCharsets.UTF_8);
            } else if (atyp == 4) {
                byte[] a = readN(in, 16);
                if (a == null) return;
                host = "[" + InetAddress.getByAddress(a).getHostAddress() + "]";
            } else {
                return;
            }
            byte[] pb = readN(in, 2);
            if (pb == null) return;
            int targetPort = ((pb[0] & 0xFF) << 8) | (pb[1] & 0xFF);

            upstream = dialUpstream(host, targetPort);
            if (upstream == null) {
                out.write(new byte[]{5, 1, 0, 1, 0, 0, 0, 0, 0, 0});
                out.flush();
                return;
            }
            active.add(upstream);
            out.write(new byte[]{5, 0, 0, 1, 0, 0, 0, 0, 0, 0});
            out.flush();
            client.setSoTimeout(0);
            upstream.setTimeout(0);
            final Upstream up = upstream;
            final Socket cl = client;
            tunnel = new Tunnel(cl, up);
            final Tunnel tun = tunnel;
            // Client -> upstream on its own thread; upstream ->
            // client on this worker. Each direction half-closes the
            // far side on exit (never a full socket close, which
            // would truncate a response still in flight after a
            // client half-close) and releases its tunnel reference;
            // the last release — or the grace timer — closes both.
            Thread a = new Thread(() -> relayStreams(
                    safeIn(cl), up.out(),
                    up::shutdownOutput,
                    () -> tun.release(true)), "firefox-relay-up");
            a.setDaemon(true);
            a.start();
            relayStreams(up.in(), out,
                    () -> {
                        try { cl.shutdownOutput(); }
                        catch (Exception ignored) {}
                    },
                    () -> tun.release(false));
        } catch (Exception ignored) {
            // finally closes both ends explicitly.
        } finally {
            // Explicit close on every path (auth failure, bad
            // request, dial failure, normal tunnel end): previously
            // the success path never closed the client socket and
            // relied on the peer, leaking fd + relay thread when
            // the peer stayed open and idle.
            if (tunnel != null) {
                tunnel.closeBoth();
            } else {
                try { client.close(); } catch (Exception ignored) {}
                try { if (upstream != null) upstream.close(); }
                catch (Exception ignored) {}
            }
            active.remove(client);
            if (upstream != null) active.remove(upstream);
        }
    }

    private static InputStream safeIn(Socket s) {
        try { return s.getInputStream(); } catch (Exception e) { return null; }
    }

    public static int parseStatus(String head) {
        if (head == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("HTTP/[0-9.]+ (\\d{3})").matcher(head);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    // ---- upstream dialling: H2 first, then H1, 2499 primary ----

    private interface Upstream {
        InputStream in();
        OutputStream out();
        void setTimeout(int ms) throws Exception;
        /** Half-close the sending side only (client EOF): the
         *  response direction must stay open. */
        void shutdownOutput();
        void close();
    }

    private static final class SocketUpstream implements Upstream {
        private final Socket socket;
        SocketUpstream(Socket s) { socket = s; }
        public InputStream in() {
            try { return socket.getInputStream(); } catch (Exception e) { return null; }
        }
        public OutputStream out() {
            try { return socket.getOutputStream(); } catch (Exception e) { return null; }
        }
        public void setTimeout(int ms) throws Exception { socket.setSoTimeout(ms); }
        public void shutdownOutput() {
            // NOT out().close(): closing a Socket's OutputStream
            // closes the whole socket, truncating the response.
            try { socket.shutdownOutput(); } catch (Exception ignored) {}
        }
        public void close() { try { socket.close(); } catch (Exception ignored) {} }
    }

    private static final class Attempt {
        Upstream up; int status; String detail = "";
    }

    private Upstream dialUpstream(String host, int targetPort) {
        List<String> attempts = new ArrayList<>();
        boolean refreshed = false;
        boolean primaryHttpStatus = false;
        int[] ports = server.port == 443 ? new int[]{443}
                : new int[]{server.port, 443};
        for (int pi = 0; pi < ports.length; pi++) {
            int upPort = ports[pi];
            if (pi > 0 && primaryHttpStatus) break; // 443 cannot fix an HTTP refusal
            for (String proto : new String[]{"h2", "h1"}) {
                while (true) {
                    String token;
                    try {
                        token = passes.passToken();
                    } catch (Exception e) {
                        attempts.add(server.hostname + ":" + upPort + " " + proto
                                + " pass " + e.getClass().getSimpleName());
                        record(attempts);
                        return null;
                    }
                    Attempt r = "h2".equals(proto)
                            ? dialH2(upPort, host, targetPort, token)
                            : dialH1(upPort, host, targetPort, token);
                    String rec = server.hostname + ":" + upPort + " " + proto
                            + " CONNECT " + (r.status > 0
                                    ? String.valueOf(r.status)
                                    : (r.detail.isEmpty() ? "no-response" : r.detail))
                            + (pi > 0 ? " (fallback)" : "");
                    attempts.add(rec);
                    if (pi == 0 && attempts.size() == 1) {
                        primaryConnect = rec;
                        primaryConnectStatus = r.status;
                    }
                    if (pi == 0 && r.status > 0) primaryHttpStatus = true;
                    record(attempts);
                    if (r.up != null) return r.up;
                    if (r.status == 401 && !refreshed) {
                        refreshed = true;
                        passes.passRefused(token);
                        continue; // retry same port+protocol with a fresh pass
                    }
                    break;
                }
            }
        }
        return null;
    }

    private void record(List<String> attempts) {
        lastConnect = Compat.join(" · ", attempts);
        lastConnectAttempts = lastConnect;
    }

    /** TLS to the Fastly server with SNI + single ALPN protocol. */
    private SSLSocket openTls(int upPort, String alpn) throws Exception {
        Socket raw = new Socket();
        try {
            raw.connect(new InetSocketAddress(server.hostname, upPort), 10000);
            raw.setSoTimeout(15000);
            // Composite trust (system roots OR bundled GlobalSign
            // Root E46): older Android stores lack that root, which
            // made every *.m1.fastly-masque.net handshake fail with
            // "Trust anchor not found" (v3.3 field diag). Hostname
            // verification stays on via HTTPS endpoint identification.
            SSLSocketFactory f = sharedFactory();
            SSLSocket tls = (SSLSocket) f.createSocket(raw, server.hostname,
                    upPort, true);
            SSLParameters params = tls.getSSLParameters();
            params.setEndpointIdentificationAlgorithm("HTTPS");
            if (!server.hostname.matches("[0-9.]+")
                    && !server.hostname.contains(":")) {
                params.setServerNames(Collections.singletonList(
                        new SNIHostName(server.hostname)));
            }
            try {
                // API 29+; NoSuchMethodError (not Exception) below that.
                params.setApplicationProtocols(new String[]{alpn});
            } catch (Throwable ignored) {
                setAlpnReflective(tls, alpn);
            }
            tls.setSSLParameters(params);
            tls.startHandshake();
            return tls;
        } catch (Exception e) {
            try { raw.close(); } catch (Exception ignored) {}
            throw e;
        }
    }

    /**
     * One shared SSLSocketFactory (hence one shared SSLContext and
     * its client SSLSession cache) for every upstream dial, instead
     * of resolving the factory per connection: repeat CONNECTs to
     * the same Fastly host can resume the TLS session (PSK /
     * session ticket) instead of a full handshake each time.
     * FirefoxTls already builds that context once (composite trust
     * manager); this only pins the reference. Hostname verification
     * and SNI are still set per-socket in openTls, so resumption
     * never skips identity checks for a different host.
     */
    private static volatile SSLSocketFactory sharedFactory;

    private static SSLSocketFactory sharedFactory() throws Exception {
        SSLSocketFactory f = sharedFactory;
        if (f == null) {
            synchronized (FirefoxProxy.class) {
                if (sharedFactory == null) {
                    sharedFactory = FirefoxTls.socketFactory();
                }
                f = sharedFactory;
            }
        }
        return f;
    }

    private static void setAlpnReflective(SSLSocket tls, String alpn) {
        try {
            byte[] name = alpn.getBytes(StandardCharsets.UTF_8);
            byte[] wire = new byte[name.length + 1];
            wire[0] = (byte) name.length;
            System.arraycopy(name, 0, wire, 1, name.length);
            tls.getClass().getMethod("setAlpnProtocols", byte[].class)
                    .invoke(tls, wire);
        } catch (Throwable ignored) {}
    }

    private static String negotiatedAlpn(SSLSocket tls) {
        try {
            String p = tls.getApplicationProtocol(); // API 29+
            if (p != null && !p.isEmpty()) return p;
        } catch (Throwable ignored) {}
        try {
            Object v = tls.getClass().getMethod("getAlpnSelectedProtocol")
                    .invoke(tls);
            if (v instanceof byte[] && ((byte[]) v).length > 0) {
                return new String((byte[]) v, StandardCharsets.UTF_8);
            }
        } catch (Throwable ignored) {}
        return null; // unknown on this API level; caller proceeds
    }

    private Attempt dialH1(int upPort, String host, int targetPort, String token) {
        Attempt r = new Attempt();
        SSLSocket tls = null;
        try {
            tls = openTls(upPort, "http/1.1");
            String authority = host + ":" + targetPort;
            String req = "CONNECT " + authority + " HTTP/1.1\r\n"
                    + "Host: " + authority + "\r\n"
                    + "Proxy-Authorization: Bearer " + token + "\r\n"
                    + "User-Agent: " + USER_AGENT + "\r\n"
                    + "Proxy-Connection: keep-alive\r\n\r\n";
            OutputStream o = tls.getOutputStream();
            o.write(req.getBytes(StandardCharsets.UTF_8));
            o.flush();
            String respHead = readHead(tls.getInputStream());
            r.status = parseStatus(respHead);
            if (r.status == 200) {
                r.up = new SocketUpstream(tls);
                return r;
            }
            if (r.status == 0) r.detail = "no-response";
        } catch (Exception e) {
            r.detail = e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : " " + e.getMessage());
        }
        try { if (tls != null) tls.close(); } catch (Exception ignored) {}
        return r;
    }

    private Attempt dialH2(int upPort, String host, int targetPort, String token) {
        Attempt r = new Attempt();
        SSLSocket tls = null;
        try {
            tls = openTls(upPort, "h2");
            String alpn = negotiatedAlpn(tls);
            if (alpn != null && !"h2".equals(alpn)) {
                r.detail = "alpn=" + alpn;
                tls.close();
                return r;
            }
            tls.setSoTimeout(0); // reader thread + latch own the deadline
            H2Upstream h2 = new H2Upstream(tls);
            h2.start(host + ":" + targetPort, token);
            if (!h2.statusLatch.await(15, TimeUnit.SECONDS)) {
                r.detail = "timeout";
                h2.close();
                return r;
            }
            r.status = h2.status;
            if (r.status == 200) {
                r.up = h2;
                return r;
            }
            if (r.status == 0) {
                r.detail = h2.error.isEmpty() ? "no-response" : h2.error;
            }
            h2.close();
            return r;
        } catch (Exception e) {
            r.detail = e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : " " + e.getMessage());
            try { if (tls != null) tls.close(); } catch (Exception ignored) {}
            return r;
        }
    }

    // ---- minimal HTTP/2 CONNECT client (RFC 7540/7541) ----

    private static final class H2Upstream implements Upstream {
        private static final int STREAM_ID = 1;
        private static final int RECV_WINDOW = 1 << 20;
        /** Hard cap on DATA bytes buffered for the local client.
         *  With WINDOW_UPDATE sent only after consumption (below) a
         *  compliant peer can never exceed RECV_WINDOW unacked, so
         *  this only fires on a peer ignoring flow control: the
         *  connection is dropped instead of buffering a large
         *  download into OOM behind a slow/dead local client. */
        private static final int MAX_QUEUED_BYTES = 4 << 20;
        private static final int MAX_HEADER_BLOCK = 64 << 10;
        private final Socket tls;
        private final InputStream tlsIn;
        private final OutputStream tlsOut;
        private final Object writeLock = new Object();
        private final Object windowLock = new Object();
        private long streamSendWindow = 65535;
        private long connSendWindow = 65535;
        private int peerInitialWindow = 65535;
        private volatile boolean closed = false;
        private volatile boolean inputClosed = false;
        private volatile boolean outClosed = false;
        volatile int status = 0;
        volatile String error = "";
        final CountDownLatch statusLatch = new CountDownLatch(1);
        private final Hpack hpack = new Hpack();
        private ByteArrayOutputStream headerBlock = null;
        private boolean headerEndStream = false;
        private final LinkedBlockingQueue<byte[]> inQueue =
                new LinkedBlockingQueue<>();
        /** Bytes in inQueue plus the unconsumed tail of curIn. */
        private final java.util.concurrent.atomic.AtomicLong queuedBytes =
                new java.util.concurrent.atomic.AtomicLong();
        /** Consumed DATA bytes not yet returned as WINDOW_UPDATE. */
        private final Object creditLock = new Object();
        private long pendingCredit = 0;
        private byte[] curIn = null;
        private int curPos = 0;

        H2Upstream(Socket tls) throws Exception {
            this.tls = tls;
            this.tlsIn = tls.getInputStream();
            this.tlsOut = tls.getOutputStream();
        }

        void start(String authority, String token) throws Exception {
            synchronized (writeLock) {
                tlsOut.write("PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n"
                        .getBytes(StandardCharsets.UTF_8));
                // SETTINGS: INITIAL_WINDOW_SIZE (0x3) = RECV_WINDOW.
                byte[] settings = new byte[6];
                settings[1] = 0x3;
                settings[2] = (byte) (RECV_WINDOW >>> 24);
                settings[3] = (byte) (RECV_WINDOW >>> 16);
                settings[4] = (byte) (RECV_WINDOW >>> 8);
                settings[5] = (byte) RECV_WINDOW;
                writeFrameLocked(0x4, 0, 0, settings);
                // Enlarge the connection receive window to match.
                writeFrameLocked(0x8, 0, 0,
                        intPayload(RECV_WINDOW - 65535));
                ByteArrayOutputStream block = new ByteArrayOutputStream();
                Hpack.literal(block, 2, "CONNECT");        // :method
                Hpack.literal(block, 1, authority);        // :authority
                Hpack.literal(block, 49, "Bearer " + token); // proxy-authorization
                Hpack.literal(block, 58, USER_AGENT);      // user-agent
                writeFrameLocked(0x1, 0x4, STREAM_ID, block.toByteArray());
                tlsOut.flush();
            }
            Thread reader = new Thread(this::readLoop, "firefox-h2-reader");
            reader.setDaemon(true);
            reader.start();
        }

        private static byte[] intPayload(int v) {
            return new byte[]{(byte) (v >>> 24), (byte) (v >>> 16),
                    (byte) (v >>> 8), (byte) v};
        }

        private void writeFrameLocked(int type, int flags, int streamId,
                                      byte[] payload) throws IOException {
            byte[] head = new byte[9];
            head[0] = (byte) (payload.length >>> 16);
            head[1] = (byte) (payload.length >>> 8);
            head[2] = (byte) payload.length;
            head[3] = (byte) type;
            head[4] = (byte) flags;
            head[5] = (byte) (streamId >>> 24);
            head[6] = (byte) (streamId >>> 16);
            head[7] = (byte) (streamId >>> 8);
            head[8] = (byte) streamId;
            tlsOut.write(head);
            tlsOut.write(payload);
        }

        private void sendFrame(int type, int flags, int streamId, byte[] payload) {
            synchronized (writeLock) {
                if (closed) return;
                try {
                    writeFrameLocked(type, flags, streamId, payload);
                    tlsOut.flush();
                } catch (Exception e) {
                    close();
                }
            }
        }

        private byte[] readFully(int n) throws IOException {
            byte[] buf = new byte[n];
            int done = 0;
            while (done < n) {
                int r = tlsIn.read(buf, done, n - done);
                if (r < 0) return null;
                done += r;
            }
            return buf;
        }

        private void readLoop() {
            try {
                while (!closed) {
                    byte[] head = readFully(9);
                    if (head == null) break;
                    int len = ((head[0] & 0xFF) << 16) | ((head[1] & 0xFF) << 8)
                            | (head[2] & 0xFF);
                    int type = head[3] & 0xFF;
                    int flags = head[4] & 0xFF;
                    int streamId = ((head[5] & 0x7F) << 24)
                            | ((head[6] & 0xFF) << 16) | ((head[7] & 0xFF) << 8)
                            | (head[8] & 0xFF);
                    if (len > (1 << 20)) { error = "frame-too-large"; break; }
                    byte[] payload = readFully(len);
                    if (payload == null) break;
                    switch (type) {
                        case 0x0: onData(flags, streamId, payload); break;
                        case 0x1: onHeaders(flags, payload, false); break;
                        case 0x9: onHeaders(flags, payload, true); break;
                        case 0x4: onSettings(flags, payload); break;
                        case 0x6: // PING
                            if ((flags & 0x1) == 0) sendFrame(0x6, 0x1, 0, payload);
                            break;
                        case 0x7: // GOAWAY
                            if (error.isEmpty()) error = "goaway";
                            inputClosed = true;
                            break;
                        case 0x3: // RST_STREAM
                            if (streamId == STREAM_ID) {
                                long code = payload.length >= 4
                                        ? ((payload[0] & 0xFFL) << 24)
                                          | ((payload[1] & 0xFFL) << 16)
                                          | ((payload[2] & 0xFFL) << 8)
                                          | (payload[3] & 0xFFL) : 0;
                                if (error.isEmpty()) error = "rst-stream " + code;
                                inputClosed = true;
                            }
                            break;
                        case 0x8: onWindowUpdate(streamId, payload); break;
                        default: break; // unknown frames are skipped
                    }
                    if (inputClosed && status == 0) break;
                }
            } catch (Exception e) {
                if (error.isEmpty() && !closed) {
                    error = e.getClass().getSimpleName();
                }
            } finally {
                inputClosed = true;
                statusLatch.countDown();
                synchronized (windowLock) { windowLock.notifyAll(); }
            }
        }

        private void onData(int flags, int streamId, byte[] payload) {
            if (streamId != STREAM_ID) return;
            int off = 0, end = payload.length;
            if ((flags & 0x8) != 0 && payload.length > 0) { // PADDED
                int pad = payload[0] & 0xFF;
                off = 1;
                end = Math.max(off, payload.length - pad);
            }
            boolean endStream = (flags & 0x1) != 0;
            if (end > off) {
                byte[] chunk = new byte[end - off];
                System.arraycopy(payload, off, chunk, 0, chunk.length);
                if (queuedBytes.addAndGet(chunk.length) > MAX_QUEUED_BYTES) {
                    // Peer is ignoring flow control (or the local
                    // client stopped reading): drop the connection
                    // rather than grow the queue without bound. The
                    // reader thread must not block here — it also
                    // owns PING/SETTINGS/WINDOW_UPDATE for uploads.
                    if (error.isEmpty()) error = "recv-queue-overflow";
                    close();
                    return;
                }
                inQueue.offer(chunk);
            }
            if (endStream) {
                inputClosed = true; // END_STREAM; no more credit needed
            } else {
                // Flow-control credit is returned only as the local
                // client actually consumes bytes (inStream.read), so
                // a fast peer is throttled by RECV_WINDOW instead of
                // filling memory. Padding is discarded on receipt,
                // i.e. already consumed, so credit it immediately;
                // the data portion is credited on read.
                int padBytes = payload.length - (end - off);
                if (padBytes > 0) addCredit(padBytes, false);
            }
        }

        /** Return consumed bytes as stream+connection WINDOW_UPDATE,
         *  batched: flush at 16 KB or when the queue has drained. */
        private void addCredit(int consumed, boolean drained) {
            long flush;
            synchronized (creditLock) {
                pendingCredit += consumed;
                if (!drained && pendingCredit < 16384) return;
                flush = pendingCredit;
                pendingCredit = 0;
            }
            if (flush <= 0 || closed || inputClosed) return;
            // WINDOW_UPDATE increment is a 31-bit field; flush is
            // bounded by RECV_WINDOW in practice, cap defensively.
            int inc = (int) Math.min(flush, Integer.MAX_VALUE);
            sendFrame(0x8, 0, STREAM_ID, intPayload(inc));
            sendFrame(0x8, 0, 0, intPayload(inc));
        }

        private void onHeaders(int flags, byte[] payload, boolean continuation) {
            int off = 0, end = payload.length;
            if (!continuation) {
                if ((flags & 0x8) != 0 && payload.length > 0) { // PADDED
                    int pad = payload[0] & 0xFF;
                    off = 1;
                    end = Math.max(off, payload.length - pad);
                }
                if ((flags & 0x20) != 0) off = Math.min(end, off + 5); // PRIORITY
                headerBlock = new ByteArrayOutputStream();
                headerEndStream = (flags & 0x1) != 0;
            }
            if (headerBlock == null) headerBlock = new ByteArrayOutputStream();
            if (headerBlock.size() + Math.max(0, end - off) > MAX_HEADER_BLOCK) {
                // CONTINUATION flood: never buffer headers unbounded.
                if (error.isEmpty()) error = "headers-too-large";
                headerBlock = null;
                close();
                return;
            }
            headerBlock.write(payload, off, Math.max(0, end - off));
            if ((flags & 0x4) == 0) return; // wait for CONTINUATION
            byte[] block = headerBlock.toByteArray();
            headerBlock = null;
            try {
                Map<String, String> headers = hpack.decode(block);
                String s = headers.get(":status");
                if (s != null && status == 0) {
                    int code = Integer.parseInt(s.trim());
                    if (code < 100 || code >= 200) { // skip 1xx
                        status = code;
                        statusLatch.countDown();
                    }
                }
            } catch (Exception e) {
                if (error.isEmpty()) error = "hpack " + e.getClass().getSimpleName();
                statusLatch.countDown();
            }
            if (headerEndStream) inputClosed = true;
        }

        private void onSettings(int flags, byte[] payload) {
            if ((flags & 0x1) != 0) return; // ACK
            for (int i = 0; i + 6 <= payload.length; i += 6) {
                int id = ((payload[i] & 0xFF) << 8) | (payload[i + 1] & 0xFF);
                long value = ((payload[i + 2] & 0xFFL) << 24)
                        | ((payload[i + 3] & 0xFFL) << 16)
                        | ((payload[i + 4] & 0xFFL) << 8)
                        | (payload[i + 5] & 0xFFL);
                if (id == 0x3) { // INITIAL_WINDOW_SIZE
                    synchronized (windowLock) {
                        streamSendWindow += value - peerInitialWindow;
                        peerInitialWindow = (int) value;
                        windowLock.notifyAll();
                    }
                }
            }
            sendFrame(0x4, 0x1, 0, new byte[0]); // SETTINGS ACK
        }

        private void onWindowUpdate(int streamId, byte[] payload) {
            if (payload.length < 4) return;
            long inc = ((payload[0] & 0x7FL) << 24)
                    | ((payload[1] & 0xFFL) << 16)
                    | ((payload[2] & 0xFFL) << 8)
                    | (payload[3] & 0xFFL);
            synchronized (windowLock) {
                if (streamId == 0) connSendWindow += inc;
                else if (streamId == STREAM_ID) streamSendWindow += inc;
                windowLock.notifyAll();
            }
        }

        private final InputStream inStream = new InputStream() {
            @Override public int read() throws IOException {
                byte[] one = new byte[1];
                int n = read(one, 0, 1);
                return n < 0 ? -1 : one[0] & 0xFF;
            }
            @Override public int read(byte[] b, int off, int len) throws IOException {
                while (curIn == null || curPos >= curIn.length) {
                    if (inputClosed && inQueue.isEmpty()) return -1;
                    try {
                        curIn = inQueue.poll(200, TimeUnit.MILLISECONDS);
                    } catch (InterruptedException e) {
                        throw new IOException("interrupted");
                    }
                    curPos = 0;
                }
                int n = Math.min(len, curIn.length - curPos);
                System.arraycopy(curIn, curPos, b, off, n);
                curPos += n;
                queuedBytes.addAndGet(-n);
                // Bytes are consumed only now: return their flow-
                // control credit (see onData). Flush immediately
                // once fully drained so the window reopens fully.
                if (!inputClosed) {
                    addCredit(n, curPos >= curIn.length && inQueue.isEmpty());
                }
                return n;
            }
        };

        private final OutputStream outStream = new OutputStream() {
            @Override public void write(int b) throws IOException {
                write(new byte[]{(byte) b}, 0, 1);
            }
            @Override public void write(byte[] b, int off, int len) throws IOException {
                int done = 0;
                while (done < len) {
                    int chunk;
                    synchronized (windowLock) {
                        while (!closed && !inputClosed
                                && (streamSendWindow <= 0 || connSendWindow <= 0)) {
                            try { windowLock.wait(1000); }
                            catch (InterruptedException e) {
                                throw new IOException("interrupted");
                            }
                        }
                        if (closed) throw new IOException("h2 closed");
                        chunk = (int) Math.min(Math.min(16384, len - done),
                                Math.min(streamSendWindow, connSendWindow));
                        if (chunk <= 0) throw new IOException("h2 stream closed");
                        streamSendWindow -= chunk;
                        connSendWindow -= chunk;
                    }
                    byte[] payload = new byte[chunk];
                    System.arraycopy(b, off + done, payload, 0, chunk);
                    synchronized (writeLock) {
                        writeFrameLocked(0x0, 0, STREAM_ID, payload);
                        tlsOut.flush();
                    }
                    done += chunk;
                }
            }
            @Override public void close() {
                if (outClosed) return;
                outClosed = true;
                sendFrame(0x0, 0x1, STREAM_ID, new byte[0]); // DATA END_STREAM
            }
        };

        public InputStream in() { return inStream; }
        public OutputStream out() { return outStream; }
        public void shutdownOutput() { // END_STREAM
            try { outStream.close(); } catch (Exception ignored) {}
        }
        public void setTimeout(int ms) throws Exception { tls.setSoTimeout(ms); }
        public void close() {
            closed = true;
            inputClosed = true;
            statusLatch.countDown();
            synchronized (windowLock) { windowLock.notifyAll(); }
            try { tls.close(); } catch (Exception ignored) {}
        }
    }

    /** HPACK (RFC 7541): literal-without-indexing encoder, full decoder. */
    static final class Hpack {
        private static final String[][] STATIC = {
                {":authority", ""}, {":method", "GET"}, {":method", "POST"},
                {":path", "/"}, {":path", "/index.html"}, {":scheme", "http"},
                {":scheme", "https"}, {":status", "200"}, {":status", "204"},
                {":status", "206"}, {":status", "304"}, {":status", "400"},
                {":status", "404"}, {":status", "500"}, {"accept-charset", ""},
                {"accept-encoding", "gzip, deflate"}, {"accept-language", ""},
                {"accept-ranges", ""}, {"accept", ""},
                {"access-control-allow-origin", ""}, {"age", ""}, {"allow", ""},
                {"authorization", ""}, {"cache-control", ""},
                {"content-disposition", ""}, {"content-encoding", ""},
                {"content-language", ""}, {"content-length", ""},
                {"content-location", ""}, {"content-range", ""},
                {"content-type", ""}, {"cookie", ""}, {"date", ""}, {"etag", ""},
                {"expect", ""}, {"expires", ""}, {"from", ""}, {"host", ""},
                {"if-match", ""}, {"if-modified-since", ""}, {"if-none-match", ""},
                {"if-range", ""}, {"if-unmodified-since", ""},
                {"last-modified", ""}, {"link", ""}, {"location", ""},
                {"max-forwards", ""}, {"proxy-authenticate", ""},
                {"proxy-authorization", ""}, {"range", ""}, {"referer", ""},
                {"refresh", ""}, {"retry-after", ""}, {"server", ""},
                {"set-cookie", ""}, {"strict-transport-security", ""},
                {"transfer-encoding", ""}, {"user-agent", ""}, {"vary", ""},
                {"via", ""}, {"www-authenticate", ""}};
        // RFC 7541 Appendix B Huffman code lengths (symbols 0..255, EOS).
        private static final int[] HUFF_LEN = {
                13, 23, 28, 28, 28, 28, 28, 28, 28, 24, 30, 28, 28, 30, 28, 28,
                28, 28, 28, 28, 28, 28, 30, 28, 28, 28, 28, 28, 28, 28, 28, 28,
                6, 10, 10, 12, 13, 6, 8, 11, 10, 10, 8, 11, 8, 6, 6, 6,
                5, 5, 5, 6, 6, 6, 6, 6, 6, 6, 7, 8, 15, 6, 12, 10,
                13, 6, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7,
                7, 7, 7, 7, 7, 7, 7, 7, 8, 7, 8, 13, 19, 13, 14, 6,
                15, 5, 6, 5, 6, 5, 6, 6, 6, 5, 7, 7, 6, 6, 6, 5,
                6, 7, 6, 5, 5, 6, 7, 7, 7, 7, 7, 15, 11, 14, 13, 28,
                20, 22, 20, 20, 22, 22, 22, 23, 22, 23, 23, 23, 23, 23, 24, 23,
                24, 24, 22, 23, 24, 23, 23, 23, 23, 21, 22, 23, 22, 23, 23, 24,
                22, 21, 20, 22, 22, 23, 23, 21, 23, 22, 22, 24, 21, 22, 23, 23,
                21, 21, 22, 21, 23, 22, 23, 23, 20, 22, 22, 22, 23, 22, 22, 23,
                26, 26, 20, 19, 22, 23, 22, 25, 26, 26, 26, 27, 27, 26, 24, 25,
                19, 21, 26, 27, 27, 26, 27, 24, 21, 21, 26, 26, 28, 27, 27, 27,
                20, 24, 20, 21, 22, 21, 21, 23, 22, 22, 25, 25, 24, 24, 26, 23,
                26, 27, 26, 26, 27, 27, 27, 27, 27, 28, 27, 27, 27, 27, 27, 26,
                30};
        private static final int[][] HUFF_CHILD = buildHuffTrie();
        private static final int[] HUFF_SYMBOL = buildHuffSymbols();

        private static Integer[] huffOrder() {
            Integer[] order = new Integer[257];
            for (int i = 0; i < 257; i++) order[i] = i;
            java.util.Arrays.sort(order, (a, b) -> HUFF_LEN[a] != HUFF_LEN[b]
                    ? HUFF_LEN[a] - HUFF_LEN[b] : a - b);
            return order;
        }

        private static int[][] buildHuffTrie() {
            List<int[]> nodes = new ArrayList<>();
            nodes.add(new int[]{-1, -1});
            // Canonical codes: symbols ordered by (length, symbol).
            int code = 0, prevLen = HUFF_LEN[huffOrder()[0]];
            for (int sym : huffOrder()) {
                int len = HUFF_LEN[sym];
                code <<= (len - prevLen);
                prevLen = len;
                int node = 0;
                for (int i = len - 1; i >= 0; i--) {
                    int bit = (code >>> i) & 1;
                    if (nodes.get(node)[bit] < 0) {
                        nodes.get(node)[bit] = nodes.size();
                        nodes.add(new int[]{-1, -1});
                    }
                    node = nodes.get(node)[bit];
                }
                code++;
            }
            return nodes.toArray(new int[0][]);
        }

        private static int[] buildHuffSymbols() {
            int[] symbols = new int[HUFF_CHILD.length];
            java.util.Arrays.fill(symbols, -1);
            int code = 0, prevLen = HUFF_LEN[huffOrder()[0]];
            for (int sym : huffOrder()) {
                int len = HUFF_LEN[sym];
                code <<= (len - prevLen);
                prevLen = len;
                int node = 0;
                for (int i = len - 1; i >= 0; i--) {
                    node = HUFF_CHILD[node][(code >>> i) & 1];
                }
                symbols[node] = sym;
                code++;
            }
            return symbols;
        }

        static String huffmanDecode(byte[] data, int off, int len) throws IOException {
            StringBuilder sb = new StringBuilder();
            int node = 0, pendingBits = 0;
            boolean pendingAllOnes = true;
            for (int i = off; i < off + len; i++) {
                for (int bitPos = 7; bitPos >= 0; bitPos--) {
                    int bit = (data[i] >>> bitPos) & 1;
                    node = HUFF_CHILD[node][bit];
                    if (node < 0) throw new IOException("bad huffman code");
                    pendingBits++;
                    if (bit == 0) pendingAllOnes = false;
                    int sym = HUFF_SYMBOL[node];
                    if (sym >= 0) {
                        if (sym == 256) throw new IOException("huffman EOS");
                        sb.append((char) sym);
                        node = 0;
                        pendingBits = 0;
                        pendingAllOnes = true;
                    }
                }
            }
            // Padding must be a <8-bit prefix of EOS (all ones).
            if (node != 0 && (pendingBits >= 8 || !pendingAllOnes)) {
                throw new IOException("bad huffman padding");
            }
            return sb.toString();
        }

        private final List<String[]> dynamic = new ArrayList<>(); // newest first
        private int dynamicSize = 0;
        private int maxDynamicSize = 4096;
        private byte[] block;
        private int pos;

        private String[] entry(int index) throws IOException {
            if (index >= 1 && index <= STATIC.length) return STATIC[index - 1];
            int dyn = index - STATIC.length - 1;
            if (dyn >= 0 && dyn < dynamic.size()) return dynamic.get(dyn);
            throw new IOException("bad hpack index " + index);
        }

        private int readInt(int prefixBits) throws IOException {
            if (pos >= block.length) throw new IOException("truncated hpack");
            int mask = (1 << prefixBits) - 1;
            int value = block[pos++] & mask;
            if (value < mask) return value;
            int shift = 0;
            while (true) {
                if (pos >= block.length) throw new IOException("truncated hpack int");
                int b = block[pos++] & 0xFF;
                value += (b & 0x7F) << shift;
                shift += 7;
                if ((b & 0x80) == 0) return value;
                if (shift > 28) throw new IOException("hpack int too long");
            }
        }

        private String readString() throws IOException {
            if (pos >= block.length) throw new IOException("truncated hpack string");
            boolean huffman = (block[pos] & 0x80) != 0;
            int len = readInt(7);
            if (pos + len > block.length) throw new IOException("truncated hpack string");
            String s = huffman
                    ? huffmanDecode(block, pos, len)
                    : new String(block, pos, len, StandardCharsets.UTF_8);
            pos += len;
            return s;
        }

        private void evict() {
            while (dynamicSize > maxDynamicSize && !dynamic.isEmpty()) {
                String[] e = dynamic.remove(dynamic.size() - 1);
                dynamicSize -= 32 + e[0].length() + e[1].length();
            }
        }

        Map<String, String> decode(byte[] headerBlock) throws IOException {
            block = headerBlock;
            pos = 0;
            Map<String, String> out = new LinkedHashMap<>();
            while (pos < block.length) {
                int b = block[pos] & 0xFF;
                if ((b & 0x80) != 0) { // indexed
                    String[] e = entry(readInt(7));
                    out.put(e[0], e[1]);
                } else if ((b & 0xC0) == 0x40) { // literal, incremental indexing
                    int nameIdx = readInt(6);
                    String name = nameIdx == 0 ? readString() : entry(nameIdx)[0];
                    String value = readString();
                    out.put(name, value);
                    dynamic.add(0, new String[]{name, value});
                    dynamicSize += 32 + name.length() + value.length();
                    evict();
                } else if ((b & 0xE0) == 0x20) { // dynamic table size update
                    maxDynamicSize = readInt(5);
                    // We never advertised a larger SETTINGS_HEADER_
                    // TABLE_SIZE, so >4096 is a protocol error — and
                    // honouring it would let repeated HEADERS grow
                    // the dynamic table without bound.
                    if (maxDynamicSize > 4096) {
                        throw new IOException("hpack table too large");
                    }
                    evict();
                } else { // literal without / never indexing
                    int nameIdx = readInt(4);
                    String name = nameIdx == 0 ? readString() : entry(nameIdx)[0];
                    out.put(name, readString());
                }
            }
            return out;
        }

        /** Literal without indexing, indexed name, raw (non-Huffman) value. */
        static void literal(ByteArrayOutputStream out, int nameIndex, String value) {
            writeInt(out, 4, 0x00, nameIndex);
            byte[] v = value.getBytes(StandardCharsets.UTF_8);
            writeInt(out, 7, 0x00, v.length);
            out.write(v, 0, v.length);
        }

        private static void writeInt(ByteArrayOutputStream out, int prefixBits,
                                     int prefix, int value) {
            int mask = (1 << prefixBits) - 1;
            if (value < mask) {
                out.write(prefix | value);
                return;
            }
            out.write(prefix | mask);
            value -= mask;
            while (value >= 128) {
                out.write((value & 0x7F) | 0x80);
                value >>>= 7;
            }
            out.write(value);
        }
    }

    private static void relayStreams(InputStream in, OutputStream out,
                                     Runnable shutdownOut, Runnable closeIn) {
        try {
            if (in == null || out == null) return;
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (Exception ignored) {
        } finally {
            try { shutdownOut.run(); } catch (Exception ignored) {}
            try { closeIn.run(); } catch (Exception ignored) {}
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
