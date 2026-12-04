package com.watchtower15.log4j2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.JsonObject;
import com.watchtower15.JsonValue;
import com.watchtower15.WatchTower15Client;
import com.watchtower15.logs.LogShipper;
import com.watchtower15.testing.MockTransport;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.ConfigurationSource;
import org.apache.logging.log4j.core.config.Configurator;
import org.apache.logging.log4j.core.impl.Log4jLogEvent;
import org.apache.logging.log4j.core.impl.MutableLogEvent;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.apache.logging.log4j.message.SimpleMessage;
import org.apache.logging.log4j.status.StatusData;
import org.apache.logging.log4j.status.StatusListener;
import org.apache.logging.log4j.status.StatusLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** L11, L12, L17 and L18's Log4j2 form. */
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

    private static List<JsonObject> lines(MockTransport transport) {
        List<JsonObject> out = new ArrayList<>();
        for (MockTransport.Recorded r : transport.requests()) {
            for (JsonValue v :
                    JsonValue.parse(r.body()).asObject().get("lines").asArray().items()) {
                out.add(v.asObject());
            }
        }
        return out;
    }

    @SuppressWarnings("deprecation")
    private static WatchTower15Appender given(LogShipper shipper) {
        WatchTower15Appender appender =
                WatchTower15Appender.newBuilder()
                        .setName("WT15")
                        .setLayout(PatternLayout.newBuilder().withPattern("%c - %m%n").build())
                        .setLogShipper(shipper)
                        .build();
        assertNotNull(appender);
        appender.start();
        return appender;
    }

    @Test
    void l11FatalIsCriticalAndAReusedEventIsFormattedAtTheCall() {
        LogShipper shipper = LogShipper.builder(client()).manualFlush(true).build();
        WatchTower15Appender appender = given(shipper);
        appender.append(
                Log4jLogEvent.newBuilder()
                        .setLoggerName("app.Svc")
                        .setLevel(Level.FATAL)
                        .setMessage(new SimpleMessage("down"))
                        .build());
        MutableLogEvent reused = new MutableLogEvent();
        reused.setLoggerName("app.Svc");
        reused.setLevel(Level.INFO);
        reused.setMessage(new SimpleMessage("first"));
        appender.append(reused);
        reused.setMessage(new SimpleMessage("second"));
        accept(1);
        shipper.flush();
        List<JsonObject> sent = lines(transport);
        assertEquals("critical", sent.get(0).get("log_level").asString());
        assertEquals("app.Svc - down", sent.get(0).get("message").asString());
        assertEquals("app.Svc - first", sent.get(1).get("message").asString());
        appender.stop();
    }

    @Test
    void l17TheBuilderTakesAGivenShipperAndLeavesItOpen() {
        LogShipper shipper = LogShipper.builder(client()).stream("given").manualFlush(true).build();
        WatchTower15Appender appender = given(shipper);
        appender.append(
                Log4jLogEvent.newBuilder()
                        .setLoggerName("app")
                        .setLevel(Level.WARN)
                        .setMessage(new SimpleMessage("careful"))
                        .build());
        appender.stop();
        accept(1);
        shipper.flush();
        JsonObject line = lines(transport).get(0);
        assertEquals("warning", line.get("log_level").asString());
        assertEquals("given", line.get("stream_name").asString());
    }

    @Test
    void anEventOfItsOwnPackageIsNotShipped() {
        LogShipper shipper = LogShipper.builder(client()).manualFlush(true).build();
        WatchTower15Appender appender = given(shipper);
        appender.append(
                Log4jLogEvent.newBuilder()
                        .setLoggerName("com.watchtower15.internal.Sender")
                        .setLevel(Level.WARN)
                        .setMessage(new SimpleMessage("retrying"))
                        .build());
        shipper.flush();
        assertTrue(transport.requests().isEmpty());
        appender.stop();
    }

    private static String xml(String attributes) {
        return "<Configuration status=\"error\"><Appenders><WatchTower15 name=\"WT15\" "
                + attributes
                + "><PatternLayout pattern=\"%m%n\"/></WatchTower15></Appenders>"
                + "<Loggers><Root level=\"info\"><AppenderRef ref=\"WT15\"/></Root></Loggers>"
                + "</Configuration>";
    }

    private static LoggerContext configure(String xml) throws Exception {
        ConfigurationSource source =
                new ConfigurationSource(
                        new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        return Configurator.initialize(null, source);
    }

    private static final class Collect implements StatusListener {
        final List<String> errors = new CopyOnWriteArrayList<>();

        @Override
        public void log(StatusData data) {
            if (Level.ERROR.equals(data.getLevel())) {
                errors.add(data.getMessage().getFormattedMessage());
            }
        }

        @Override
        public Level getStatusLevel() {
            return Level.ERROR;
        }

        @Override
        public void close() {}
    }

    @Test
    void l12AndL18FromTheFileItsAttributesThenTheVariablesThenNoTokenThenAMalformedApiKey()
            throws Exception {
        try (Loopback server = new Loopback()) {
            LoggerContext first =
                    configure(
                            xml("logsToken=\"" + TOKEN + "\" ingestUrl=\"" + server.url() + "\""));
            first.getLogger("app").info("from the attributes");
            Configurator.shutdown(first);
            assertEquals("from the attributes", server.lines().get(0).get("message").asString());

            WatchTower15Appender.env =
                    name ->
                            Map.of("WT15_LOGS_TOKEN", TOKEN, "WT15_INGEST_URL", server.url())
                                    .get(name);
            LoggerContext second = configure(xml(""));
            second.getLogger("app").info("from the variables");
            Configurator.shutdown(second);
            assertEquals("from the variables", server.lines().get(1).get("message").asString());

            WatchTower15Appender.env = name -> null;
            Collect collect = new Collect();
            StatusLogger.getLogger().registerListener(collect);
            LoggerContext third = configure(xml(""));
            third.getLogger("app").info("nobody reads this");
            Configurator.shutdown(third);
            long named =
                    collect.errors.stream()
                            .filter(m -> m.contains("logsToken") && m.contains("WT15_LOGS_TOKEN"))
                            .count();
            assertEquals(1, named, collect.errors.toString());
            assertEquals(2, server.lines().size());

            WatchTower15Appender.env = name -> name.equals("WT15_API_KEY") ? "not-a-key" : null;
            LoggerContext fourth =
                    configure(
                            xml("logsToken=\"" + TOKEN + "\" ingestUrl=\"" + server.url() + "\""));
            fourth.getLogger("app").info("beside a bad api key");
            Configurator.shutdown(fourth);
            assertEquals(3, server.lines().size());
            assertFalse(server.lines().get(2).get("message").asString().isEmpty());
        }
    }
}
