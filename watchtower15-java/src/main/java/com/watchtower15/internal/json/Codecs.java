package com.watchtower15.internal.json;

import com.watchtower15.JsonArray;
import com.watchtower15.JsonObject;
import com.watchtower15.JsonValue;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/** The codecs of the JSON types, and the helpers the generated codecs call. */
public final class Codecs {
    /** Text. */
    public static final Codec<String> STRING = unsupported();

    /** An integer. */
    public static final Codec<Long> LONG = unsupported();

    /** A number. */
    public static final Codec<Double> DOUBLE = unsupported();

    /** A boolean. */
    public static final Codec<Boolean> BOOLEAN = unsupported();

    /** An instant, from epoch milliseconds. */
    public static final Codec<Instant> INSTANT = unsupported();

    /** A date, as ISO text. */
    public static final Codec<LocalDate> DATE = unsupported();

    /** Raw JSON. */
    public static final Codec<JsonValue> JSON_VALUE = unsupported();

    private Codecs() {}

    private static <T> Codec<T> unsupported() {
        return new Codec<T>() {
            @Override
            public T read(JsonReader in) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void write(JsonWriter out, T value) {
                throw new UnsupportedOperationException();
            }
        };
    }

    /** A list of the element codec's type. */
    public static <T> Codec<List<T>> list(Codec<T> element) {
        throw new UnsupportedOperationException();
    }

    /** A map, by text, of the element codec's type. */
    public static <T> Codec<Map<String, T>> map(Codec<T> element) {
        throw new UnsupportedOperationException();
    }

    /** An open enum, read and written as text. */
    public static <T extends OpenEnum> Codec<T> open(Function<String, T> of) {
        throw new UnsupportedOperationException();
    }

    /** A request class, written through its own writer and never read. */
    public static <T extends JsonWritable> Codec<T> writable() {
        throw new UnsupportedOperationException();
    }

    /** The object a model writes. */
    public static <T> JsonObject toJsonObject(Codec<T> codec, T value) {
        throw new UnsupportedOperationException();
    }

    /** The array a tuple writes. */
    public static <T> JsonArray toJsonArray(Codec<T> codec, T value) {
        throw new UnsupportedOperationException();
    }

    /** A model read from an object already read. */
    public static <T> T fromJson(Codec<T> codec, JsonObject json) {
        throw new UnsupportedOperationException();
    }

    /**
     * Reads the next value as an object; anything else is an UnexpectedResponseException naming the
     * type.
     */
    public static JsonObject objectOf(JsonReader in, String typeName) {
        throw new UnsupportedOperationException();
    }

    /** The text of a member of an object, or null when it has none or it is not text. */
    public static @Nullable String constOf(JsonObject json, String name) {
        throw new UnsupportedOperationException();
    }

    /**
     * Positions the reader on a tuple's member, a missing one an UnexpectedResponseException naming
     * the tuple.
     */
    public static JsonReader position(JsonReader in, String typeName, int index) {
        throw new UnsupportedOperationException();
    }
}
