package com.watchtower15.internal;

import com.watchtower15.JsonObject;
import com.watchtower15.JsonValue;
import com.watchtower15.RequestOptions;
import com.watchtower15.ResponseInfo;
import com.watchtower15.errors.ApiException;
import com.watchtower15.errors.InvalidPayloadException;
import com.watchtower15.errors.UnexpectedResponseException;
import com.watchtower15.ingest.IngestResult;
import com.watchtower15.internal.json.Json;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.GZIPOutputStream;
import org.jspecify.annotations.Nullable;

/**
 * The shared push: cut chunks under the caps, gzip, key each chunk, send in order, fold the
 * answers.
 */
public final class ChunkPusher {
    private static final Pattern KEY = Pattern.compile("[\\x21-\\x7E]{1,100}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private ChunkPusher() {}

    private static final class Chunk {
        private final byte[] json;
        private final int count;
        private final boolean backfill;

        Chunk(byte[] json, int count, boolean backfill) {
            this.json = json;
            this.count = count;
            this.backfill = backfill;
        }
    }

    /** What a push is, apart from its items. */
    public static final class Target {
        private final String kind;
        private final String envelopeKey;
        private final String operation;
        private final String url;
        private final Sender.Credential credential;
        private final int maxItems;
        private final int maxBytes;

        /** A push target: metrics or logs. */
        @SuppressWarnings("checkstyle:ParameterNumber")
        public Target(
                String kind,
                String envelopeKey,
                String operation,
                String url,
                Sender.Credential credential,
                int maxItems,
                int maxBytes) {
            this.kind = kind;
            this.envelopeKey = envelopeKey;
            this.operation = operation;
            this.url = url;
            this.credential = credential;
            this.maxItems = maxItems;
            this.maxBytes = maxBytes;
        }
    }

    /**
     * Pushes the items, each already encoded once; {@code backfill} says which are old enough to
     * need a content key (metrics only).
     */
    public static IngestResult push(
            Sender sender,
            Target target,
            List<String> items,
            List<Boolean> backfill,
            @Nullable String callerKey,
            @Nullable RequestOptions options) {
        if (items.isEmpty()) {
            return IngestResult.empty(target.kind);
        }
        if (callerKey != null && !KEY.matcher(callerKey).matches()) {
            throw new InvalidPayloadException(
                    "the idempotency key must be 1 to 100 printable ASCII characters, with no space");
        }
        if (options != null && options.idempotencyKey() != null) {
            throw new InvalidPayloadException(
                    "the idempotency key of a push is its own argument, never a request option");
        }
        String tokenHash = sender.tokenHash(target.credential);
        String open = "{\"" + target.envelopeKey + "\":[";
        int overhead = open.length() + 2;
        List<byte[]> encoded = new ArrayList<>();
        for (int index = 0; index < items.size(); index++) {
            byte[] bytes = items.get(index).getBytes(StandardCharsets.UTF_8);
            if (bytes.length + overhead > target.maxBytes) {
                throw new InvalidPayloadException(
                        "item "
                                + index
                                + " is "
                                + bytes.length
                                + " bytes encoded, over the "
                                + target.maxBytes
                                + "-byte cap of one request");
            }
            encoded.add(bytes);
        }
        List<Chunk> chunks = cut(open, overhead, encoded, backfill, target);
        byte[] nonceBytes = new byte[16];
        RANDOM.nextBytes(nonceBytes);
        String nonce = hex(nonceBytes);
        boolean accepted = false;
        long count = 0;
        long sent = 0;
        Map<String, Long> rejected = IngestResult.zeroRejected(target.kind);
        List<String> batchIds = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        List<JsonObject> raw = new ArrayList<>();
        ResponseInfo last = null;
        int done = 0;
        String countField = target.kind.equals("metrics") ? "points" : "lines";
        for (int index = 0; index < chunks.size(); index++) {
            Chunk chunk = chunks.get(index);
            String key;
            if (callerKey != null) {
                key = chunks.size() == 1 ? callerKey : callerKey + "/" + index;
            } else {
                String material = tokenHash + "\n" + index + "\n" + Sender.sha256(chunk.json);
                if (!chunk.backfill) {
                    material = material + "\n" + nonce;
                }
                key = "wt15java-" + Sender.sha256(material.getBytes(StandardCharsets.UTF_8));
            }
            Sender.Answer answer;
            try {
                answer =
                        sender.execute(
                                new Sender.Request(
                                        ErrorMapper.INGEST,
                                        target.credential,
                                        target.operation,
                                        "POST",
                                        target.url,
                                        Sender.Policy.IDEMPOTENT_WRITE,
                                        gzip(chunk.json),
                                        Map.of(
                                                "Content-Type",
                                                "application/json",
                                                "Idempotency-Key",
                                                key),
                                        false),
                                options);
            } catch (ApiException e) {
                if (done > 0) {
                    e.withPartialResult(
                            new IngestResult(
                                    target.kind,
                                    accepted,
                                    count,
                                    sent,
                                    rejected,
                                    batchIds,
                                    keys,
                                    done,
                                    raw,
                                    last));
                }
                throw e;
            }
            JsonObject data = data(answer);
            last = answer.info();
            done++;
            sent += chunk.count;
            accepted =
                    accepted
                            || (data.has("accepted")
                                    && data.get("accepted").isBoolean()
                                    && data.get("accepted").asBoolean());
            if (data.has(countField) && data.get(countField).isNumber()) {
                count += data.get(countField).asLong();
            }
            if (data.has("batch_id") && data.get("batch_id").isString()) {
                batchIds.add(data.get("batch_id").asString());
            }
            keys.add(key);
            raw.add(data);
            if (target.kind.equals("metrics")
                    && data.has("rejected")
                    && data.get("rejected").isObject()) {
                for (Map.Entry<String, JsonValue> reason :
                        data.get("rejected").asObject().members().entrySet()) {
                    if (reason.getValue().isNumber()) {
                        rejected.merge(reason.getKey(), reason.getValue().asLong(), Long::sum);
                    }
                }
            }
        }
        return new IngestResult(
                target.kind, accepted, count, sent, rejected, batchIds, keys, done, raw, last);
    }

    private static List<Chunk> cut(
            String open, int overhead, List<byte[]> items, List<Boolean> backfill, Target target) {
        List<Chunk> chunks = new ArrayList<>();
        List<byte[]> current = new ArrayList<>();
        int size = overhead;
        boolean old = false;
        for (int index = 0; index < items.size(); index++) {
            byte[] item = items.get(index);
            int add = item.length + (current.isEmpty() ? 0 : 1);
            if (!current.isEmpty()
                    && (current.size() >= target.maxItems || size + add > target.maxBytes)) {
                chunks.add(chunk(open, current, old));
                current = new ArrayList<>();
                size = overhead;
                old = false;
                add = item.length;
            }
            current.add(item);
            size += add;
            old = old || (index < backfill.size() && backfill.get(index));
        }
        chunks.add(chunk(open, current, old));
        return chunks;
    }

    private static Chunk chunk(String open, List<byte[]> items, boolean old) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(open.getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                out.write(',');
            }
            out.writeBytes(items.get(i));
        }
        out.writeBytes("]}".getBytes(StandardCharsets.UTF_8));
        return new Chunk(out.toByteArray(), items.size(), old);
    }

    private static byte[] gzip(byte[] json) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(json);
        } catch (IOException e) {
            throw new InvalidPayloadException("the batch cannot be compressed");
        }
        return out.toByteArray();
    }

    /** The <code>data</code> member of an ingest answer. */
    public static JsonObject data(Sender.Answer answer) {
        JsonValue value;
        try {
            value = Json.parse(answer.response().bodyText());
        } catch (RuntimeException e) {
            throw unexpected(answer, "the answer is not valid JSON");
        }
        if (!value.isObject()
                || !value.asObject().has("data")
                || !value.asObject().get("data").isObject()) {
            throw unexpected(answer, "the answer has no data object");
        }
        return value.asObject().get("data").asObject();
    }

    private static UnexpectedResponseException unexpected(Sender.Answer answer, String what) {
        return new UnexpectedResponseException(
                "WatchTower15 API: " + what,
                new ApiException.Details()
                        .statusCode(answer.response().status())
                        .responseInfo(answer.info()));
    }

    /** Lower-case hex of the bytes. */
    public static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder();
        for (byte b : bytes) {
            out.append(Character.forDigit((b >> 4) & 15, 16))
                    .append(Character.forDigit(b & 15, 16));
        }
        return out.toString();
    }
}
