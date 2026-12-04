package com.watchtower15;

/** Raw JSON the SDK carries: a value it has no type for, or one it keeps as received. */
public class JsonValue {
    JsonValue() {}

    /** Whether this is JSON <code>null</code>. */
    public boolean isNull() {
        throw new UnsupportedOperationException();
    }

    /** This value as an object; anything else is a ConfigurationException. */
    public JsonObject asObject() {
        throw new UnsupportedOperationException();
    }

    /** This value as an array; anything else is a ConfigurationException. */
    public JsonArray asArray() {
        throw new UnsupportedOperationException();
    }

    /** This value as text; anything else is a ConfigurationException. */
    public String asString() {
        throw new UnsupportedOperationException();
    }

    /** The JSON text of this value. */
    public String toJsonString() {
        throw new UnsupportedOperationException();
    }

    /** Parses JSON text. */
    public static JsonValue parse(String json) {
        throw new UnsupportedOperationException();
    }
}
