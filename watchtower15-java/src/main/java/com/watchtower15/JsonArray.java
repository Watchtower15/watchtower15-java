package com.watchtower15;

import java.util.List;

/** A JSON array. */
public final class JsonArray extends JsonValue {
    JsonArray() {}

    /** An array holding the given items. */
    public static JsonArray of(List<JsonValue> items) {
        throw new UnsupportedOperationException();
    }

    /** The items. */
    public List<JsonValue> items() {
        throw new UnsupportedOperationException();
    }
}
