package com.watchtower15.logback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.core.joran.spi.JoranException;
import ch.qos.logback.core.status.Status;
import com.watchtower15.JsonObject;
import com.watchtower15.WatchTower15Client;
import com.watchtower15.logs.LogShipper;
import com.watchtower15.testing.MockTransport;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** L7 to L10, L16 and L18's Logback form. */
class WatchTower15AppenderTest {
    private static final String HEX =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final String TOKEN = "wt15ls_" + HEX;

    private final MockTransport transport = new MockTransport();

    @AfterEach
    void restore() {
        WatchTower15Appender.env = System::getenv;
    }

    private WatchTower15Client client() {
        return WatchTower15Client.builder().logsToken(TOKEN).transport(transport).build();
    }

    private void accept(int times) {
        for (int i = 0; i < times; i++) {
            transport.enqueue(
                    MockTransport.json(
                            200,
                            "{\"status\":\"success\",\"status_code\":200,\"data\":{\"accepted\":true,"
                                    + "\"batch_id\":\"b\",\"lines\":1},\"request_id\":\"r\","
                                    + "\"timestamp\":0}"));
        }
    }

    private static PatternLayoutEncoder pattern(LoggerContext context, String text) {
        PatternLayoutEncoder encoder = new PatternLayoutEncoder();
        encoder.setContext(context);
        encoder.setPattern(text);
        encoder.start();
        return encoder;
    }

    private static Logger attach(LoggerContext context, WatchTower15Appender appender) {
        appender.setContext(context);
        appender.setName("WT15");
        appender.start();
        Logger root = context.getLogger(Logger.ROOT_LOGGER_NAME);
        root.setLevel(Level.DEBUG);
        root.addAppender(appender);
        return root;
    }

    private static List<JsonObject> lines(MockTransport transport) {
        List<JsonObject> out = new java.util.ArrayList<>();
        for (MockTransport.Recorded r : transport.requests()) {
            for (var v :
                    com.watchtower15.JsonValue.parse(r.body())
                            .asObject()
                            .get("lines")
                            .asArray()
                            .items()) {
                out.add(v.asObject());
            }
        }
        return out;
    }

    @Test
    void l7AWarnWithAnExceptionCarriesTheTraceAndTheLevel() {
        LoggerContext context = new LoggerContext();
        LogShipper shipper = LogShipper.builder(client()).manualFlush(true).build();
        WatchTower15Appender appender = new WatchTower15Appender();
        appender.setLogShipper(shipper);
        attach(context, appender);
        context.getLogger("com.example.Svc").warn("disk low", new RuntimeException("boom"));
        accept(1);
        shipper.flush();
        JsonObject line = lines(transport).get(0);
        assertEquals("warning", line.get("log_level").asString());
        String message = line.get("message").asString();
        assertTrue(message.startsWith("com.example.Svc - disk low"));
        assertTrue(message.contains("java.lang.RuntimeException: boom"));
        assertFalse(message.endsWith("\n"));
        context.stop();
    }

    @Test
    void l8ItsOwnRecordsAndTheShipperThreadsAreNotShipped() throws Exception {
        LoggerContext context = new LoggerContext();
        LogShipper shipper = LogShipper.builder(client()).manualFlush(true).build();
        WatchTower15Appender appender = new WatchTower15Appender();
        appender.setLogShipper(shipper);
        attach(context, appender);
        context.getLogger("com.watchtower15.internal.Sender").warn("retrying");
        Thread thread =
                new Thread(
                        () -> context.getLogger("app").warn("from the pipe"),
                        "watchtower15-logs-shipper");
        thread.start();
        thread.join();
        shipper.flush();
        assertTrue(transport.requests().isEmpty());
        context.getLogger("app").info("shipped");
        accept(1);
        shipper.flush();
        assertEquals(1, lines(transport).size());
        context.stop();
    }

    @Test
    void l9AnInvalidStreamIsLeftOutAndAValidOneKept() throws Exception {
        try (Loopback server = new Loopback()) {
            for (String stream : new String[] {"bad stream!", "billing"}) {
                LoggerContext context = new LoggerContext();
                WatchTower15Appender appender = new WatchTower15Appender();
                appender.setLogsToken(TOKEN);
                appender.setIngestUrl(server.url());
                appender.setStream(stream);
                appender.setEncoder(pattern(context, "%msg%n"));
                attach(context, appender).info("hello " + stream);
                context.stop();
            }
            List<JsonObject> received = server.lines();
            assertEquals(2, received.size());
            assertFalse(received.get(0).has("stream_name"));
            assertEquals("billing", received.get(1).get("stream_name").asString());
        }
    }

    @Test
    void l10AContextStopSendsWhatIsQueuedFromABuiltPipe() throws Exception {
        try (Loopback server = new Loopback()) {
            LoggerContext context = new LoggerContext();
            WatchTower15Appender appender = new WatchTower15Appender();
            appender.setLogsToken(TOKEN);
            appender.setIngestUrl(server.url());
            appender.setEncoder(pattern(context, "%msg%n"));
            Logger root = attach(context, appender);
            for (int i = 0; i < 300; i++) {
                root.info("line " + i);
            }
            long start = System.nanoTime();
            context.stop();
            assertTrue((System.nanoTime() - start) / 1_000_000 < 3500);
            assertEquals(300, server.lines().size());
            assertFalse(appender.isStarted());
        }
    }

    @Test
    void l16AGivenShipperIsUsedAsItIsAndLeftOpen() {
        LoggerContext context = new LoggerContext();
        LogShipper shipper = LogShipper.builder(client()).stream("given").manualFlush(true).build();
        WatchTower15Appender appender = new WatchTower15Appender();
        appender.setLogShipper(shipper);
        appender.setLogsToken("wt15ls_" + "f".repeat(64));
        appender.setStream("ignored");
        appender.setEncoder(pattern(context, "%msg%n"));
        Logger root = attach(context, appender);
        root.info("one");
        root.info("two");
        context.stop();
        accept(1);
        shipper.flush();
        List<JsonObject> sent = lines(transport);
        assertEquals(2, sent.size());
        assertEquals("given", sent.get(0).get("stream_name").asString());
        assertEquals("given", sent.get(1).get("stream_name").asString());
        shipper.close(Duration.ofSeconds(1));
    }

    private static final String XML_HEAD =
            "<configuration><appender name=\"WT15\""
                    + " class=\"com.watchtower15.logback.WatchTower15Appender\">";
    private static final String XML_TAIL =
            "<encoder class=\"ch.qos.logback.classic.encoder.PatternLayoutEncoder\">"
                    + "<pattern>%msg%n</pattern></encoder></appender>"
                    + "<root level=\"INFO\"><appender-ref ref=\"WT15\"/></root></configuration>";

    private static LoggerContext configure(String xml) throws JoranException {
        LoggerContext context = new LoggerContext();
        JoranConfigurator configurator = new JoranConfigurator();
        configurator.setContext(context);
        configurator.doConfigure(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        return context;
    }

    private static List<Status> errors(LoggerContext context) {
        return context.getStatusManager().getCopyOfStatusList().stream()
                .filter(s -> s.getLevel() == Status.ERROR)
                .toList();
    }

    @Test
    void l18AFromTheFileItsAttributesThenTheVariablesThenNoTokenThenAMalformedApiKey()
            throws Exception {
        try (Loopback server = new Loopback()) {
            LoggerContext first =
                    configure(
                            XML_HEAD
                                    + "<logsToken>"
                                    + TOKEN
                                    + "</logsToken><ingestUrl>"
                                    + server.url()
                                    + "</ingestUrl>"
                                    + XML_TAIL);
            first.getLogger("app").info("from the attributes");
            first.stop();
            assertEquals("from the attributes", server.lines().get(0).get("message").asString());

            WatchTower15Appender.env =
                    name ->
                            Map.of("WT15_LOGS_TOKEN", TOKEN, "WT15_INGEST_URL", server.url())
                                    .get(name);
            LoggerContext second = configure(XML_HEAD + XML_TAIL);
            second.getLogger("app").info("from the variables");
            second.stop();
            assertEquals("from the variables", server.lines().get(1).get("message").asString());

            WatchTower15Appender.env = name -> null;
            LoggerContext third = configure(XML_HEAD + XML_TAIL);
            third.getLogger("app").info("nobody reads this");
            List<Status> problems = errors(third);
            assertEquals(1, problems.size());
            assertTrue(problems.get(0).getMessage().contains("logsToken"));
            assertTrue(problems.get(0).getMessage().contains("WT15_LOGS_TOKEN"));
            third.stop();
            assertEquals(2, server.lines().size());

            WatchTower15Appender.env = name -> name.equals("WT15_API_KEY") ? "not-a-key" : null;
            LoggerContext fourth =
                    configure(
                            XML_HEAD
                                    + "<logsToken>"
                                    + TOKEN
                                    + "</logsToken><ingestUrl>"
                                    + server.url()
                                    + "</ingestUrl>"
                                    + XML_TAIL);
            fourth.getLogger("app").info("beside a bad api key");
            assertTrue(errors(fourth).isEmpty());
            fourth.stop();
            assertEquals(3, server.lines().size());
        }
    }
}
