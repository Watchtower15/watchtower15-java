package com.watchtower15;

import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.internal.json.Json;
import java.math.BigDecimal;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/** Raw JSON the SDK carries: a value it has no type for, or one it keeps as received. */
public class JsonValue {
    /** What a value is. */
    public enum Kind {
        /** JSON <code>null</code>. */
        NULL,
        /** <code>true</code> or <code>false</code>. */
        BOOLEAN,
        /** A number, kept as the text it came as. */
        NUMBER,
        /** Text. */
        STRING,
        /** An object. */
        OBJECT,
        /** An array. */
        ARRAY
    }

    private static final JsonValue NULL_VALUE = new JsonValue(Kind.NULL, "null");
    private static final JsonValue TRUE = new JsonValue(Kind.BOOLEAN, "true");
    private static final JsonValue FALSE = new JsonValue(Kind.BOOLEAN, "false");

    private final Kind kind;
    private final String text;

    JsonValue(Kind kind, String text) {
        this.kind = kind;
        this.text = text;
    }

    /** JSON <code>null</code>. */
    public static JsonValue nullValue() {
        return NULL_VALUE;
    }

    /** A boolean. */
    public static JsonValue of(boolean value) {
        return value ? TRUE : FALSE;
    }

    /** An integer. */
    public static JsonValue of(long value) {
        return new JsonValue(Kind.NUMBER, Long.toString(value));
    }

    /** A number; NaN and the infinities are not JSON and are refused. */
    public static JsonValue of(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new ConfigurationException("a JSON number cannot be NaN or infinite");
        }
        return new JsonValue(
                Kind.NUMBER, BigDecimal.valueOf(value).stripTrailingZeros().toPlainString());
    }

    /** Text. */
    public static JsonValue of(String value) {
        return new JsonValue(Kind.STRING, value);
    }

    /** A number given as its JSON text. */
    public static JsonValue number(String jsonNumber) {
        try {
            new BigDecimal(jsonNumber);
        } catch (NumberFormatException e) {
            throw new ConfigurationException("not a JSON number: " + jsonNumber);
        }
        return new JsonValue(Kind.NUMBER, jsonNumber);
    }

    /** What this value is. */
    public Kind kind() {
        return kind;
    }

    /** Whether this is JSON <code>null</code>. */
    public boolean isNull() {
        return kind == Kind.NULL;
    }

    /** Whether this is an object. */
    public boolean isObject() {
        return kind == Kind.OBJECT;
    }

    /** Whether this is an array. */
    public boolean isArray() {
        return kind == Kind.ARRAY;
    }

    /** Whether this is text. */
    public boolean isString() {
        return kind == Kind.STRING;
    }

    /** Whether this is a number. */
    public boolean isNumber() {
        return kind == Kind.NUMBER;
    }

    /** Whether this is a boolean. */
    public boolean isBoolean() {
        return kind == Kind.BOOLEAN;
    }

    /** This value as an object; anything else is a ConfigurationException. */
    public JsonObject asObject() {
        throw new ConfigurationException("expected a JSON object, found " + kind);
    }

    /** This value as an array; anything else is a ConfigurationException. */
    public JsonArray asArray() {
        throw new ConfigurationException("expected a JSON array, found " + kind);
    }

    /** This value as text; anything else is a ConfigurationException. */
    public String asString() {
        if (kind != Kind.STRING) {
            throw new ConfigurationException("expected JSON text, found " + kind);
        }
        return text;
    }

    /**
     * This value as a long; a number with a fraction or beyond a long is a ConfigurationException.
     */
    public long asLong() {
        if (kind != Kind.NUMBER) {
            throw new ConfigurationException("expected a JSON number, found " + kind);
        }
        try {
            return new BigDecimal(text).longValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            throw new ConfigurationException("the number " + text + " is not a long");
        }
    }

    /** This value as a double. */
    public double asDouble() {
        if (kind != Kind.NUMBER) {
            throw new ConfigurationException("expected a JSON number, found " + kind);
        }
        return Double.parseDouble(text);
    }

    /** This value as a boolean. */
    public boolean asBoolean() {
        if (kind != Kind.BOOLEAN) {
            throw new ConfigurationException("expected a JSON boolean, found " + kind);
        }
        return text.equals("true");
    }

    /** A number as its JSON text, as it came. */
    public String asNumberText() {
        if (kind != Kind.NUMBER) {
            throw new ConfigurationException("expected a JSON number, found " + kind);
        }
        return text;
    }

    /** The JSON text of this value. */
    public String toJsonString() {
        return Json.write(this);
    }

    /**
     * Parses JSON text within the SDK's bounds; text that is not one JSON value is a
     * ConfigurationException.
     */
    public static JsonValue parse(String json) {
        return Json.parse(json);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof JsonValue v
                && v.getClass() == getClass()
                && kind == v.kind
                && text.equals(v.text);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, text);
    }

    @Override
    public String toString() {
        return toJsonString();
    }
}
