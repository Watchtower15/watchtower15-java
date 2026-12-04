package com.watchtower15.logback;

import com.sun.net.httpserver.HttpServer;
import com.watchtower15.JsonValue;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.GZIPInputStream;

/** A loopback ingest server that records each pushed body and accepts it. */
final class Loopback implements AutoCloseable {
    private final HttpServer server;
    private final List<String> bodies = new CopyOnWriteArrayList<>();

    Loopback() throws IOException {
        server =
                HttpServer.create(
                        new InetSocketAddress(
                                InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), 0),
                        0);
        server.createContext(
                "/",
                exchange -> {
                    try (exchange) {
                        InputStream in = exchange.getRequestBody();
                        byte[] raw = in.readAllBytes();
                        if (raw.length > 2 && (raw[0] & 0xff) == 0x1f && (raw[1] & 0xff) == 0x8b) {
                            raw =
                                    new GZIPInputStream(new java.io.ByteArrayInputStream(raw))
                                            .readAllBytes();
                        }
                        bodies.add(new String(raw, StandardCharsets.UTF_8));
                        byte[] answer =
                                ("{\"status\":\"success\",\"status_code\":200,\"data\":{\"accepted\":true,"
                                                + "\"batch_id\":\"b\",\"lines\":1},\"request_id\":\"r\","
                                                + "\"timestamp\":0}")
                                        .getBytes(StandardCharsets.UTF_8);
                        exchange.getResponseHeaders().add("Content-Type", "application/json");
                        exchange.sendResponseHeaders(200, answer.length);
                        exchange.getResponseBody().write(answer);
                    }
                });
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** Every line received, as its JSON object, in order. */
    List<com.watchtower15.JsonObject> lines() {
        List<com.watchtower15.JsonObject> out = new ArrayList<>();
        for (String body : bodies) {
            for (JsonValue v : JsonValue.parse(body).asObject().get("lines").asArray().items()) {
                out.add(v.asObject());
            }
        }
        return out;
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
