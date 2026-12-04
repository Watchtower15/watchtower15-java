package com.watchtower15.modulepath;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.lang.module.Configuration;
import java.lang.module.ModuleFinder;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.Test;

/**
 * The Micrometer registry publishing one step inside a module layer made from the module path
 * (§3.6): the core's qualified export of <code>internal.pipe</code> to the registry's automatic
 * module is proven where a modular application meets it, with the push found on a loopback server.
 */
class RegistryThroughQualifiedExportTest {
    private static final String METRICS = "wt15ms_" + "0123456789abcdef".repeat(4);

    @Test
    void theRegistryPublishesAStepThroughTheQualifiedExport() throws Exception {
        List<String> bodies = new CopyOnWriteArrayList<>();
        HttpServer server =
                HttpServer.create(
                        new InetSocketAddress(
                                InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), 0),
                        0);
        server.createContext(
                "/",
                exchange -> {
                    try (exchange) {
                        byte[] raw = exchange.getRequestBody().readAllBytes();
                        if (raw.length > 2 && (raw[0] & 0xff) == 0x1f && (raw[1] & 0xff) == 0x8b) {
                            raw = new GZIPInputStream(new ByteArrayInputStream(raw)).readAllBytes();
                        }
                        bodies.add(new String(raw, StandardCharsets.UTF_8));
                        byte[] answer =
                                ("{\"status\":\"success\",\"status_code\":200,\"data\":{\"accepted\":true,"
                                                + "\"batch_id\":\"b\",\"points\":1},\"request_id\":\"r\","
                                                + "\"timestamp\":0}")
                                        .getBytes(StandardCharsets.UTF_8);
                        exchange.getResponseHeaders().add("Content-Type", "application/json");
                        exchange.sendResponseHeaders(200, answer.length);
                        exchange.getResponseBody().write(answer);
                    }
                });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort();
            Path[] entries =
                    Arrays.stream(System.getProperty("wt15.modulePath").split(File.pathSeparator))
                            .map(Path::of)
                            .toArray(Path[]::new);
            Configuration configuration =
                    Configuration.resolve(
                            ModuleFinder.of(entries),
                            List.of(ModuleLayer.boot().configuration()),
                            ModuleFinder.of(),
                            List.of("com.watchtower15", "com.watchtower15.micrometer"));
            ModuleLayer layer =
                    ModuleLayer.boot()
                            .defineModulesWithOneLoader(
                                    configuration, ClassLoader.getSystemClassLoader());
            ClassLoader loader = layer.findLoader("com.watchtower15.micrometer");
            Class<?> clientType = loader.loadClass("com.watchtower15.WatchTower15Client");
            Object clientBuilder = clientType.getMethod("builder").invoke(null);
            Class<?> clientBuilderType = clientBuilder.getClass();
            clientBuilderType
                    .getMethod("metricsToken", String.class)
                    .invoke(clientBuilder, METRICS);
            clientBuilderType.getMethod("ingestUrl", String.class).invoke(clientBuilder, url);
            Object client = clientBuilderType.getMethod("build").invoke(clientBuilder);
            Class<?> selectionType = loader.loadClass("com.watchtower15.micrometer.MeterSelection");
            Object selection =
                    selectionType.getMethod("named", String.class).invoke(null, "orders.shipped");
            Class<?> registryType =
                    loader.loadClass("com.watchtower15.micrometer.WatchTower15MeterRegistry");
            Object registryBuilder =
                    registryType.getMethod("builder", clientType).invoke(null, client);
            Class<?> registryBuilderType = registryBuilder.getClass();
            registryBuilderType
                    .getMethod("meter", selectionType)
                    .invoke(registryBuilder, selection);
            Object registry = registryBuilderType.getMethod("build").invoke(registryBuilder);
            Class<?> meterRegistryType =
                    loader.loadClass("io.micrometer.core.instrument.MeterRegistry");
            Class<?> counterType = loader.loadClass("io.micrometer.core.instrument.Counter");
            Object counter =
                    meterRegistryType
                            .getMethod("counter", String.class, String[].class)
                            .invoke(registry, "orders.shipped", new String[0]);
            counterType.getMethod("increment").invoke(counter);
            registryType.getMethod("close").invoke(registry);
            assertEquals(1, bodies.size());
            assertTrue(bodies.get(0).contains("orders.shipped"), bodies.get(0));
            assertTrue(bodies.get(0).contains("\"points\""));
        } finally {
            server.stop(0);
        }
    }
}
