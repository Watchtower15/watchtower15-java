package com.watchtower15.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import com.watchtower15.errors.ApiConnectionException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** J7 to J10: redirects, size and time bounds, connect failures, the client set, a private CA. */
class TransportTest {
    private HttpServer server;
    private final List<AutoCloseable> closers = new ArrayList<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext(
                "/redirect",
                x -> {
                    x.getResponseHeaders()
                            .add("Location", "http://other.example.invalid/secret?token=1");
                    x.sendResponseHeaders(302, -1);
                    x.close();
                });
        server.createContext(
                "/big",
                x -> {
                    x.sendResponseHeaders(200, 17L * 1024 * 1024);
                    try (OutputStream out = x.getResponseBody()) {
                        byte[] chunk = new byte[1024 * 1024];
                        for (int i = 0; i < 17; i++) {
                            out.write(chunk);
                        }
                    } catch (IOException e) {
                        // the client cancelled at the cap
                    }
                });
        server.createContext(
                "/slow",
                x -> {
                    x.sendResponseHeaders(200, 100);
                    try (OutputStream out = x.getResponseBody()) {
                        out.write(new byte[10]);
                        out.flush();
                        Thread.sleep(3000);
                        out.write(new byte[90]);
                    } catch (IOException | InterruptedException e) {
                        // the client gave up
                    }
                });
        server.createContext("/ok", x -> reply(x, 200, "{\"ok\":true}"));
        server.start();
    }

    @AfterEach
    void stop() throws Exception {
        server.stop(0);
        for (AutoCloseable c : closers) {
            c.close();
        }
    }

    private static void reply(HttpExchange x, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        x.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = x.getResponseBody()) {
            out.write(bytes);
        }
    }

    private String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    private static TransportRequest get(String url) {
        return new TransportRequest(
                "GET", url, Map.of("accept", List.of("application/json")), null);
    }

    private static TransportOptions options(long timeoutMs, long connectMs) {
        return new TransportOptions(Duration.ofMillis(timeoutMs), Duration.ofMillis(connectMs));
    }

    @Test
    void j7_a_redirect_is_an_answer_and_is_never_followed() {
        JdkHttpTransport transport = new JdkHttpTransport();
        TransportResponse r = transport.execute(get(url("/redirect")), options(5000, 2000));
        assertEquals(302, r.status());
        assertTrue(r.header("Location").orElseThrow().contains("other.example.invalid"));
        assertEquals(200, transport.execute(get(url("/ok")), options(5000, 2000)).status());
    }

    @Test
    void j7_an_answer_past_the_cap_is_too_large() {
        JdkHttpTransport transport = new JdkHttpTransport();
        ApiConnectionException e =
                assertThrows(
                        ApiConnectionException.class,
                        () -> transport.execute(get(url("/big")), options(30000, 2000)));
        assertTrue(e.isResponseTooLarge());
        assertTrue(e.wasSent());
        assertFalse(e.isTimeout());
        TransportResponse small =
                transport.execute(
                        get(url("/big")),
                        new TransportOptions(
                                Duration.ofSeconds(30), Duration.ofSeconds(2), 20L * 1024 * 1024));
        assertEquals(17L * 1024 * 1024, small.body().length);
    }

    @Test
    void j7_a_body_slower_than_the_timeout_times_out() {
        JdkHttpTransport transport = new JdkHttpTransport();
        long start = System.nanoTime();
        ApiConnectionException e =
                assertThrows(
                        ApiConnectionException.class,
                        () -> transport.execute(get(url("/slow")), options(700, 2000)));
        assertTrue(e.isTimeout());
        assertTrue(e.wasSent());
        assertTrue(
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 2500,
                "the body was bounded by the call's timeout");
    }

    @Test
    void j8_connect_refused_and_connect_timeout_were_not_sent() throws IOException {
        int closedPort;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closedPort = s.getLocalPort();
        }
        JdkHttpTransport transport = new JdkHttpTransport();
        ApiConnectionException refused =
                assertThrows(
                        ApiConnectionException.class,
                        () ->
                                transport.execute(
                                        get("http://127.0.0.1:" + closedPort + "/"),
                                        options(3000, 1000)));
        assertFalse(refused.wasSent());
        assertFalse(refused.isTimeout());
        // a listener whose backlog is full never completes a connect
        try (ServerSocket full = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            List<Socket> held = new ArrayList<>();
            try {
                for (int i = 0; i < 4; i++) {
                    Socket s = new Socket();
                    held.add(s);
                    try {
                        s.connect(
                                new InetSocketAddress(
                                        InetAddress.getLoopbackAddress(), full.getLocalPort()),
                                200);
                    } catch (IOException e) {
                        break;
                    }
                }
                ApiConnectionException timeout =
                        assertThrows(
                                ApiConnectionException.class,
                                () ->
                                        transport.execute(
                                                get(
                                                        "http://127.0.0.1:"
                                                                + full.getLocalPort()
                                                                + "/"),
                                                options(3000, 300)));
                assertFalse(timeout.wasSent());
            } finally {
                for (Socket s : held) {
                    s.close();
                }
            }
        }
    }

    @Test
    void j9_the_set_of_clients_never_grows_past_four() {
        JdkHttpTransport transport = new JdkHttpTransport();
        assertEquals(1, transport.clientCount());
        transport.execute(get(url("/ok")), options(5000, 1000));
        transport.execute(get(url("/ok")), options(5000, 1000));
        transport.execute(get(url("/ok")), options(5000, 2000));
        assertEquals(2, transport.clientCount(), "two connect timeouts, two clients");
        for (int i = 0; i < 10; i++) {
            TransportResponse r =
                    transport.execute(
                            get(url("/ok")),
                            options(5000, i < 2 ? 1000L * (i + 1) : 3000 + 100L * i));
            assertEquals(200, r.status());
        }
        assertEquals(4, transport.clientCount());
        assertEquals(
                6,
                transport.madeForCall(),
                "ten distinct connect timeouts, two already held: two more join the set, the other six are made for their call");
        assertEquals(transport.madeForCall(), transport.releasedForCall());
        if (Runtime.version().feature() >= 21) {
            assertEquals(transport.madeForCall(), transport.closedForCall());
        } else {
            assertEquals(0, transport.closedForCall());
        }
    }

    @Test
    void j10_a_private_ca_is_accepted_through_an_ssl_context_and_an_unknown_one_refused(
            @TempDir Path dir) throws Exception {
        Path store = dir.resolve("server.p12");
        Process p =
                new ProcessBuilder(
                                Path.of(System.getProperty("java.home"), "bin", "keytool")
                                        .toString(),
                                "-genkeypair",
                                "-alias",
                                "server",
                                "-keyalg",
                                "RSA",
                                "-keysize",
                                "2048",
                                "-storetype",
                                "PKCS12",
                                "-keystore",
                                store.toString(),
                                "-storepass",
                                "changeit",
                                "-dname",
                                "CN=localhost",
                                "-ext",
                                "san=dns:localhost,ip:127.0.0.1",
                                "-validity",
                                "2")
                        .redirectErrorStream(true)
                        .start();
        assertEquals(
                0,
                p.waitFor(),
                new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (var in = Files.newInputStream(store)) {
            ks.load(in, "changeit".toCharArray());
        }
        KeyManagerFactory kmf =
                KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, "changeit".toCharArray());
        SSLContext serverContext = SSLContext.getInstance("TLS");
        serverContext.init(kmf.getKeyManagers(), null, null);
        HttpsServer https =
                HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        https.setHttpsConfigurator(new HttpsConfigurator(serverContext));
        https.createContext("/ok", x -> reply(x, 200, "{}"));
        https.start();
        try {
            TrustManagerFactory tmf =
                    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            KeyStore trust = KeyStore.getInstance("PKCS12");
            trust.load(null, null);
            trust.setCertificateEntry("private-ca", ks.getCertificate("server"));
            tmf.init(trust);
            SSLContext clientContext = SSLContext.getInstance("TLS");
            clientContext.init(null, tmf.getTrustManagers(), null);
            String target = "https://localhost:" + https.getAddress().getPort() + "/ok";
            assertEquals(
                    200,
                    JdkHttpTransport.withSslContext(clientContext)
                            .execute(get(target), options(5000, 2000))
                            .status());
            ApiConnectionException e =
                    assertThrows(
                            ApiConnectionException.class,
                            () -> new JdkHttpTransport().execute(get(target), options(5000, 2000)));
            assertNotNull(e.getMessage());
            assertFalse(e.wasSent());
        } finally {
            https.stop(0);
        }
    }
}
