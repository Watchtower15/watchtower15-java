package com.watchtower15.internal.json;

import com.watchtower15.JsonArray;
import com.watchtower15.JsonObject;
import com.watchtower15.JsonValue;
import com.watchtower15.errors.UnexpectedResponseException;
import java.io.IOException;
import java.io.StringWriter;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/** The codecs of the JSON types, and the helpers the generated codecs call. */
public final class Codecs {
    /** Text. */
    public static final Codec<String> STRING =
            new Codec<>() {
                @Override
                public String read(JsonReader in) {
                    return in.nextString();
                }

                @Override
                public void write(JsonWriter out, String value) {
                    out.stringValue(value);
                }
            };

    /** An integer. */
    public static final Codec<Long> LONG =
            new Codec<>() {
                @Override
                public Long read(JsonReader in) {
                    return in.nextLong();
                }

                @Override
                public void write(JsonWriter out, Long value) {
                    out.longValue(value);
                }
            };

    /** A number. */
    public static final Codec<Double> DOUBLE =
            new Codec<>() {
                @Override
                public Double read(JsonReader in) {
                    return in.nextDouble();
                }

                @Override
                public void write(JsonWriter out, Double value) {
                    out.doubleValue(value);
                }
            };

    /** A boolean. */
    public static final Codec<Boolean> BOOLEAN =
            new Codec<>() {
                @Override
                public Boolean read(JsonReader in) {
                    return in.nextBoolean();
                }

                @Override
                public void write(JsonWriter out, Boolean value) {
                    out.booleanValue(value);
                }
            };

    /** An instant, from epoch milliseconds. */
    public static final Codec<Instant> INSTANT =
            new Codec<>() {
                @Override
                public Instant read(JsonReader in) {
                    long millis = in.nextLong();
                    try {
                        return Instant.ofEpochMilli(millis);
                    } catch (ArithmeticException | java.time.DateTimeException e) {
                        throw new UnexpectedResponseException(
                                "the instant " + millis + " is out of range");
                    }
                }

                @Override
                public void write(JsonWriter out, Instant value) {
                    out.longValue(value.toEpochMilli());
                }
            };

    /** A date, as ISO text. */
    public static final Codec<LocalDate> DATE =
            new Codec<>() {
                @Override
                public LocalDate read(JsonReader in) {
                    String text = in.nextString();
                    try {
                        return LocalDate.parse(text);
                    } catch (DateTimeParseException e) {
                        throw new UnexpectedResponseException("the date is not YYYY-MM-DD");
                    }
                }

                @Override
                public void write(JsonWriter out, LocalDate value) {
                    out.stringValue(value.toString());
                }
            };

    /** Raw JSON. */
    public static final Codec<JsonValue> JSON_VALUE =
            new Codec<>() {
                @Override
                public JsonValue read(JsonReader in) {
                    return in.readJsonValue();
                }

                @Override
                public void write(JsonWriter out, JsonValue value) {
                    out.jsonValue(value);
                }
            };

    private Codecs() {}

    /** A list of the element codec's type. */
    public static <T> Codec<List<T>> list(Codec<T> element) {
        return new Codec<>() {
            @Override
            public List<T> read(JsonReader in) {
                List<T> out = new ArrayList<>();
                in.beginArray();
                while (in.hasNext()) {
                    if (in.peekNull()) {
                        in.nextNull();
                    } else {
                        out.add(element.read(in));
                    }
                }
                in.endArray();
                return Collections.unmodifiableList(out);
            }

            @Override
            public void write(JsonWriter out, List<T> value) {
                out.beginArray();
                for (T item : value) {
                    element.write(out, item);
                }
                out.endArray();
            }
        };
    }

    /** A map, by text, of the element codec's type. */
    public static <T> Codec<Map<String, T>> map(Codec<T> element) {
        return new Codec<>() {
            @Override
            public Map<String, T> read(JsonReader in) {
                Map<String, T> out = new LinkedHashMap<>();
                in.beginObject();
                while (in.hasNext()) {
                    String name = in.nextName();
                    if (in.peekNull()) {
                        in.nextNull();
                    } else {
                        out.put(name, element.read(in));
                    }
                }
                in.endObject();
                return Collections.unmodifiableMap(out);
            }

            @Override
            public void write(JsonWriter out, Map<String, T> value) {
                out.beginObject();
                for (Map.Entry<String, T> e : value.entrySet()) {
                    out.name(e.getKey());
                    element.write(out, e.getValue());
                }
                out.endObject();
            }
        };
    }

    /** An open enum, read and written as text. */
    public static <T extends OpenEnum> Codec<T> open(Function<String, T> of) {
        return new Codec<>() {
            @Override
            public T read(JsonReader in) {
                return of.apply(in.nextString());
            }

            @Override
            public void write(JsonWriter out, T value) {
                out.stringValue(value.value());
            }
        };
    }

    /** A request class, written through its own writer and never read. */
    public static <T extends JsonWritable> Codec<T> writable() {
        return new Codec<>() {
            @Override
            public T read(JsonReader in) {
                throw new UnsupportedOperationException("a request class is only written");
            }

            @Override
            public void write(JsonWriter out, T value) {
                value.writeJson(out);
            }
        };
    }

    private static <T> String text(Codec<T> codec, T value) {
        StringWriter sw = new StringWriter();
        try (JacksonWriter w = new JacksonWriter(Json.generator(sw))) {
            codec.write(w, value);
        } catch (IOException e) {
            throw new UnexpectedResponseException("the value cannot be written");
        }
        return sw.toString();
    }

    /** The object a model writes. */
    public static <T> JsonObject toJsonObject(Codec<T> codec, T value) {
        return Json.parse(text(codec, value)).asObject();
    }

    /** The array a tuple writes. */
    public static <T> JsonArray toJsonArray(Codec<T> codec, T value) {
        return Json.parse(text(codec, value)).asArray();
    }

    /** A model read from an object already read. */
    public static <T> T fromJson(Codec<T> codec, JsonObject json) {
        return Json.read(
                codec, json.toJsonString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /**
     * Reads the next value as an object; anything else is an UnexpectedResponseException naming the
     * type.
     */
    public static JsonObject objectOf(JsonReader in, String typeName) {
        JsonValue v = in.readJsonValue();
        if (!v.isObject()) {
            throw new UnexpectedResponseException(
                    "expected a JSON object for " + typeName + ", found " + v.kind());
        }
        return v.asObject();
    }

    /** The text of a member of an object, or null when it has none or it is not text. */
    public static @Nullable String constOf(JsonObject json, String name) {
        if (!json.has(name)) {
            return null;
        }
        JsonValue v = json.get(name);
        return v.isString() ? v.asString() : null;
    }

    /**
     * Checks that a tuple has its member at an index; a missing one is an
     * UnexpectedResponseException naming the tuple.
     */
    public static JsonReader position(JsonReader in, String typeName, int index) {
        if (!in.hasNext()) {
            throw new UnexpectedResponseException(
                    "the array for " + typeName + " has no position " + index);
        }
        return in;
    }
}
