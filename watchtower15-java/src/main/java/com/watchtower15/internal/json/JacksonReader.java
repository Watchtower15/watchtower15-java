package com.watchtower15.internal.json;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.watchtower15.JsonArray;
import com.watchtower15.JsonObject;
import com.watchtower15.JsonValue;
import com.watchtower15.errors.UnexpectedResponseException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * The reader the codecs read through, over jackson-core. A malformed or oversized body is an
 * UnexpectedResponseException.
 */
public final class JacksonReader implements JsonReader, AutoCloseable {
    private final JsonParser parser;
    private @Nullable JsonToken peeked;
    private boolean started;

    /** A reader over a parser made by {@link Json}. */
    public JacksonReader(JsonParser parser) {
        this.parser = parser;
    }

    private JsonToken peek() {
        if (peeked == null) {
            try {
                peeked = parser.nextToken();
                started = true;
            } catch (IOException e) {
                throw failure(e);
            }
        }
        return peeked == null ? JsonToken.NOT_AVAILABLE : peeked;
    }

    private JsonToken take() {
        JsonToken t = peek();
        peeked = null;
        if (t == JsonToken.NOT_AVAILABLE) {
            throw new UnexpectedResponseException("the body ended before the value did");
        }
        return t;
    }

    private static UnexpectedResponseException failure(IOException e) {
        return new UnexpectedResponseException(
                "the body is not valid JSON within the SDK's bounds: "
                        + e.getClass().getSimpleName());
    }

    private UnexpectedResponseException expected(String what, JsonToken found) {
        return new UnexpectedResponseException("expected " + what + ", found " + found);
    }

    /** Fails unless the body holds nothing after the value. */
    void expectEnd() throws IOException {
        if (started && peek() != JsonToken.NOT_AVAILABLE) {
            throw new UnexpectedResponseException("the body holds more than one JSON value");
        }
    }

    @Override
    public void beginObject() {
        JsonToken t = take();
        if (t != JsonToken.START_OBJECT) {
            throw expected("an object", t);
        }
    }

    @Override
    public void endObject() {
        JsonToken t = take();
        if (t != JsonToken.END_OBJECT) {
            throw expected("the end of an object", t);
        }
    }

    @Override
    public void beginArray() {
        JsonToken t = take();
        if (t != JsonToken.START_ARRAY) {
            throw expected("an array", t);
        }
    }

    @Override
    public void endArray() {
        JsonToken t = take();
        if (t != JsonToken.END_ARRAY) {
            throw expected("the end of an array", t);
        }
    }

    @Override
    public boolean hasNext() {
        JsonToken t = peek();
        return t != JsonToken.END_OBJECT
                && t != JsonToken.END_ARRAY
                && t != JsonToken.NOT_AVAILABLE;
    }

    @Override
    public String nextName() {
        JsonToken t = take();
        if (t != JsonToken.FIELD_NAME) {
            throw expected("a member name", t);
        }
        try {
            return parser.currentName();
        } catch (IOException | RuntimeException e) {
            throw new UnexpectedResponseException("the member name cannot be read");
        }
    }

    @Override
    public void skipValue() {
        JsonToken t = take();
        if (t == JsonToken.START_OBJECT || t == JsonToken.START_ARRAY) {
            try {
                parser.skipChildren();
            } catch (IOException e) {
                throw failure(e);
            }
        }
    }

    @Override
    public boolean peekNull() {
        return peek() == JsonToken.VALUE_NULL;
    }

    @Override
    public void nextNull() {
        JsonToken t = take();
        if (t != JsonToken.VALUE_NULL) {
            throw expected("null", t);
        }
    }

    @Override
    public String nextString() {
        JsonToken t = take();
        if (t != JsonToken.VALUE_STRING) {
            throw expected("text", t);
        }
        try {
            return parser.getText();
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public long nextLong() {
        JsonToken t = take();
        if (t != JsonToken.VALUE_NUMBER_INT) {
            throw expected("an integer", t);
        }
        try {
            return parser.getLongValue();
        } catch (IOException e) {
            throw new UnexpectedResponseException("the integer is not a long");
        }
    }

    @Override
    public double nextDouble() {
        JsonToken t = take();
        if (t != JsonToken.VALUE_NUMBER_INT && t != JsonToken.VALUE_NUMBER_FLOAT) {
            throw expected("a number", t);
        }
        try {
            return parser.getDoubleValue();
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public boolean nextBoolean() {
        JsonToken t = take();
        if (t == JsonToken.VALUE_TRUE) {
            return true;
        }
        if (t == JsonToken.VALUE_FALSE) {
            return false;
        }
        throw expected("a boolean", t);
    }

    @Override
    public JsonValue readJsonValue() {
        JsonToken t = take();
        try {
            return switch (t) {
                case START_OBJECT -> {
                    Map<String, JsonValue> members = new LinkedHashMap<>();
                    while (hasNext()) {
                        String name = nextName();
                        members.put(name, readJsonValue());
                    }
                    endObject();
                    yield JsonObject.of(members);
                }
                case START_ARRAY -> {
                    List<JsonValue> items = new ArrayList<>();
                    while (hasNext()) {
                        items.add(readJsonValue());
                    }
                    endArray();
                    yield JsonArray.of(items);
                }
                case VALUE_STRING -> JsonValue.of(parser.getText());
                case VALUE_NUMBER_INT, VALUE_NUMBER_FLOAT -> JsonValue.number(parser.getText());
                case VALUE_TRUE -> JsonValue.of(true);
                case VALUE_FALSE -> JsonValue.of(false);
                case VALUE_NULL -> JsonValue.nullValue();
                default -> throw expected("a value", t);
            };
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public void close() throws IOException {
        parser.close();
    }
}
