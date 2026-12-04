package com.watchtower15.ingest;

import com.watchtower15.RequestOptions;
import com.watchtower15.errors.InvalidPayloadException;
import com.watchtower15.internal.ChunkPusher;
import com.watchtower15.internal.Sender;
import com.watchtower15.internal.Utf8;
import com.watchtower15.internal.generated.House;
import com.watchtower15.internal.json.JacksonWriter;
import com.watchtower15.internal.json.Json;
import java.io.IOException;
import java.io.StringWriter;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Pushes log lines. */
public final class LogsPublisher {
    /** The server cuts <code>message</code> and <code>raw_line</code> here. */
    public static final int MAX_TEXT_BYTES = (int) House.CAPS_MESSAGE_BYTES;

    private static final String PATH = "/api/log-sources/ingest";
    private static final DateTimeFormatter AT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    private final Sender sender;

    /** The publisher of a client; the client makes it. */
    public LogsPublisher(Sender sender) {
        this.sender = sender;
    }

    /** The hex SHA-256 of the log token. */
    public String tokenHash() {
        return sender.tokenHash(Sender.Credential.LOGS);
    }

    /** The clock of the client the publisher belongs to. */
    public com.watchtower15.SdkClock clock() {
        return sender.clock();
    }

    /** Pushes the lines, in chunks of at most 1,000 lines and 5,000,000 bytes. */
    public IngestResult push(List<LogLine> lines) {
        return push(lines, null, null);
    }

    /** Pushes the lines under the caller's key: 1 to 100 printable ASCII characters, no space. */
    public IngestResult push(List<LogLine> lines, @Nullable String idempotencyKey) {
        return push(lines, idempotencyKey, null);
    }

    /** Pushes the lines with the call's options. */
    public IngestResult push(List<LogLine> lines, @Nullable RequestOptions options) {
        return push(lines, null, options);
    }

    /** Pushes the lines under the caller's key and with the call's options. */
    public IngestResult push(
            List<LogLine> lines,
            @Nullable String idempotencyKey,
            @Nullable RequestOptions options) {
        if (lines.isEmpty()) {
            return IngestResult.empty("logs");
        }
        sender.tokenHash(Sender.Credential.LOGS);
        List<String> encoded = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            LogLine line = lines.get(index);
            if (line.message().isBlank()) {
                throw new InvalidPayloadException(
                        "line " + index + " needs a message that is not blank");
            }
            encoded.add(encode(line));
        }
        return ChunkPusher.push(
                sender,
                new ChunkPusher.Target(
                        "logs",
                        "lines",
                        "logSources.ingest",
                        sender.ingestUrl() + PATH,
                        Sender.Credential.LOGS,
                        (int) House.CAPS_LOGS_MAX_ITEMS,
                        (int) House.CAPS_LOGS_MAX_BYTES),
                encoded,
                List.of(),
                idempotencyKey,
                options);
    }

    private static String encode(LogLine line) {
        StringWriter text = new StringWriter();
        try (JacksonWriter out = new JacksonWriter(Json.generator(text))) {
            out.beginObject();
            out.name("message");
            out.stringValue(Utf8.cut(line.message(), MAX_TEXT_BYTES));
            if (line.loggedAt() != null) {
                out.name("logged_at");
                out.stringValue(AT.format(line.loggedAt()));
            }
            if (line.logLevel() != null) {
                out.name("log_level");
                out.stringValue(line.logLevel());
            }
            if (line.streamName() != null) {
                out.name("stream_name");
                out.stringValue(line.streamName());
            }
            if (line.rawLine() != null) {
                out.name("raw_line");
                out.stringValue(Utf8.cut(line.rawLine(), MAX_TEXT_BYTES));
            }
            out.endObject();
        } catch (IOException e) {
            throw new InvalidPayloadException("a line cannot be encoded as JSON");
        }
        return text.toString();
    }
}
