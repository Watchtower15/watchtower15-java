package com.watchtower15.modulepath;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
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
 * The Log4j 2 appender built from a <code>log4j2.xml</code> inside a module layer made from the
 * module path (§3.6): log4j-core's builder-field reflection into the appender's module (D30's
 * <code>opens</code>) is proven where a modular application meets it, with the line found on a
 * loopback server.
 */
class Log4j2FromFileTest {
    private static final String TOKEN = "wt15ls_" + "0123456789abcdef".repeat(4);

    @Test
    void theAppenderBuiltFromItsFileShipsALineThroughTheModulePath() throws Exception {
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
                                                + "\"batch_id\":\"b\",\"lines\":1},\"request_id\":\"r\","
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
            String xml =
                    "<Configuration status=\"error\"><Appenders><WatchTower15 name=\"WT15\""
                            + " logsToken=\""
                            + TOKEN
                            + "\" ingestUrl=\""
                            + url
                            + "\"><PatternLayout pattern=\"%m%n\"/></WatchTower15></Appenders>"
                            + "<Loggers><Root level=\"info\"><AppenderRef ref=\"WT15\"/></Root></Loggers>"
                            + "</Configuration>";
            Path[] entries =
                    Arrays.stream(System.getProperty("wt15.modulePath").split(File.pathSeparator))
                            .map(Path::of)
                            .toArray(Path[]::new);
            Configuration configuration =
                    Configuration.resolve(
                            ModuleFinder.of(entries),
                            List.of(ModuleLayer.boot().configuration()),
                            ModuleFinder.of(),
                            List.of("com.watchtower15", "com.watchtower15.log4j2"));
            ModuleLayer layer =
                    ModuleLayer.boot()
                            .defineModulesWithOneLoader(
                                    configuration, ClassLoader.getSystemClassLoader());
            ClassLoader loader = layer.findLoader("com.watchtower15.log4j2");
            Class<?> configurator =
                    loader.loadClass("org.apache.logging.log4j.core.config.Configurator");
            Class<?> sourceType =
                    loader.loadClass("org.apache.logging.log4j.core.config.ConfigurationSource");
            Class<?> contextType = loader.loadClass("org.apache.logging.log4j.core.LoggerContext");
            Class<?> loggerType = loader.loadClass("org.apache.logging.log4j.Logger");
            Object source =
                    sourceType
                            .getConstructor(InputStream.class)
                            .newInstance(
                                    new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
            Object context =
                    configurator
                            .getMethod("initialize", ClassLoader.class, sourceType)
                            .invoke(null, loader, source);
            Object logger = contextType.getMethod("getLogger", String.class).invoke(context, "app");
            loggerType.getMethod("info", String.class).invoke(logger, "hello from the module path");
            configurator.getMethod("shutdown", contextType).invoke(null, context);
            assertEquals(1, bodies.size());
            assertTrue(bodies.get(0).contains("hello from the module path"), bodies.get(0));
            assertTrue(bodies.get(0).contains("\"lines\""));
        } finally {
            server.stop(0);
        }
    }
}
