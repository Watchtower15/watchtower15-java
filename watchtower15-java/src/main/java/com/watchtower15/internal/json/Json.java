package com.watchtower15.internal.json;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.watchtower15.JsonObject;
import com.watchtower15.JsonValue;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.errors.UnexpectedResponseException;
import com.watchtower15.internal.Require;
import java.io.IOException;
import java.io.StringWriter;
import org.jspecify.annotations.Nullable;

/**
 * The SDK's own JSON factory, with its own bounds: an application's process-wide constraints change
 * nothing here.
 */
public final class Json {
    /** The deepest nesting read. */
    public static final int MAX_NESTING_DEPTH = 1_000;

    /** The longest number read, in characters. */
    public static final int MAX_NUMBER_LENGTH = 1_000;

    /** The longest string read, in characters. */
    public static final int MAX_STRING_LENGTH = 16_777_216;

    private static final JsonFactory FACTORY =
            JsonFactory.builder()
                    .streamReadConstraints(
                            StreamReadConstraints.builder()
                                    .maxNestingDepth(MAX_NESTING_DEPTH)
                                    .maxNumberLength(MAX_NUMBER_LENGTH)
                                    .maxStringLength(MAX_STRING_LENGTH)
                                    .build())
                    .build();

    private Json() {}

    /** A parser over bytes. */
    public static JsonParser parser(byte[] bytes) throws IOException {
        return FACTORY.createParser(bytes);
    }

    /** A parser over text. */
    public static JsonParser parser(String text) throws IOException {
        return FACTORY.createParser(text);
    }

    /** A generator into a writer. */
    public static JsonGenerator generator(java.io.Writer writer) throws IOException {
        return FACTORY.createGenerator(writer);
    }

    /**
     * The bytes of a body, read through a codec; anything the codec or the bounds refuse is an
     * UnexpectedResponseException.
     */
    public static <T> T read(Codec<T> codec, byte[] bytes) {
        boolean before = Require.beginReading();
        try (JacksonReader in = new JacksonReader(parser(bytes))) {
            T value = codec.read(in);
            in.expectEnd();
            return value;
        } catch (IOException e) {
            throw new UnexpectedResponseException(
                    "the body is not valid JSON within the SDK's bounds: "
                            + e.getClass().getSimpleName());
        } catch (ConfigurationException e) {
            throw new UnexpectedResponseException(
                    "the body does not match the schema: " + e.getMessage());
        } finally {
            Require.endReading(before);
        }
    }

    /** What an answer's envelope holds: its data, its meta and its paging fields. */
    public static final class Envelope<T> {
        private final @Nullable T data;
        private final @Nullable JsonObject meta;
        private final @Nullable Long total;
        private final @Nullable Long currentPage;
        private final @Nullable Long perPage;
        private final @Nullable Long lastPage;
        private final @Nullable String nextCursor;

        @SuppressWarnings("checkstyle:ParameterNumber")
        Envelope(
                @Nullable T data,
                @Nullable JsonObject meta,
                @Nullable Long total,
                @Nullable Long currentPage,
                @Nullable Long perPage,
                @Nullable Long lastPage,
                @Nullable String nextCursor) {
            this.data = data;
            this.meta = meta;
            this.total = total;
            this.currentPage = currentPage;
            this.perPage = perPage;
            this.lastPage = lastPage;
            this.nextCursor = nextCursor;
        }

        /** The decoded <code>data</code>, or null when the answer has none or it is null. */
        public @Nullable T data() {
            return data;
        }

        /** The <code>meta</code> object, when the answer has one. */
        public @Nullable JsonObject meta() {
            return meta;
        }

        /** The <code>total</code>, when the answer has one. */
        public @Nullable Long total() {
            return total;
        }

        /** The <code>current_page</code> of a page list. */
        public @Nullable Long currentPage() {
            return currentPage;
        }

        /** The <code>per_page</code> of a page list. */
        public @Nullable Long perPage() {
            return perPage;
        }

        /** The <code>last_page</code> of a page list. */
        public @Nullable Long lastPage() {
            return lastPage;
        }

        /** The <code>next_cursor</code> of a time list, when it is not empty. */
        public @Nullable String nextCursor() {
            return nextCursor;
        }
    }

    /**
     * Reads an answer's envelope, the <code>data</code> member through the codec; anything the
     * codec or the bounds refuse is an UnexpectedResponseException.
     */
    public static <T> Envelope<T> readEnvelope(byte[] bytes, Codec<T> data) {
        boolean before = Require.beginReading();
        try (JacksonReader in = new JacksonReader(parser(bytes))) {
            T value = null;
            JsonObject meta = null;
            Long total = null;
            Long currentPage = null;
            Long perPage = null;
            Long lastPage = null;
            String cursor = null;
            in.beginObject();
            while (in.hasNext()) {
                String name = in.nextName();
                switch (name) {
                    case "data" -> {
                        if (in.peekNull()) {
                            in.nextNull();
                        } else {
                            value = data.read(in);
                        }
                    }
                    case "meta" -> {
                        JsonValue v = in.readJsonValue();
                        meta = v.isObject() ? v.asObject() : null;
                    }
                    case "total" -> total = number(in.readJsonValue());
                    case "current_page" -> currentPage = number(in.readJsonValue());
                    case "per_page" -> perPage = number(in.readJsonValue());
                    case "last_page" -> lastPage = number(in.readJsonValue());
                    case "next_cursor" -> {
                        JsonValue v = in.readJsonValue();
                        cursor = v.isString() && !v.asString().isEmpty() ? v.asString() : null;
                    }
                    default -> in.skipValue();
                }
            }
            in.endObject();
            in.expectEnd();
            return new Envelope<>(value, meta, total, currentPage, perPage, lastPage, cursor);
        } catch (IOException e) {
            throw new UnexpectedResponseException(
                    "the body is not valid JSON within the SDK's bounds: "
                            + e.getClass().getSimpleName());
        } catch (ConfigurationException e) {
            throw new UnexpectedResponseException(
                    "the body does not match the schema: " + e.getMessage());
        } finally {
            Require.endReading(before);
        }
    }

    private static @Nullable Long number(JsonValue v) {
        if (!v.isNumber()) {
            return null;
        }
        try {
            return v.asLong();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Parses one JSON value from text; text that is not one is a ConfigurationException. */
    public static JsonValue parse(String text) {
        try (JacksonReader in = new JacksonReader(parser(text))) {
            JsonValue value = in.readJsonValue();
            in.expectEnd();
            return value;
        } catch (IOException | UnexpectedResponseException e) {
            throw new ConfigurationException("not a JSON value within the SDK's bounds");
        }
    }

    /** The JSON text of a value. */
    public static String write(JsonValue value) {
        StringWriter out = new StringWriter();
        try (JacksonWriter w = new JacksonWriter(generator(out))) {
            w.jsonValue(value);
        } catch (IOException e) {
            throw new ConfigurationException("the value cannot be written");
        }
        return out.toString();
    }
}
