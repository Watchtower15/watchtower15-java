package com.watchtower15;

import java.util.Map;
import java.util.Set;

/** A JSON object. */
public final class JsonObject extends JsonValue {
    JsonObject() {}

    /** An object holding the given members, in order. */
    public static JsonObject of(Map<String, JsonValue> members) {
        throw new UnsupportedOperationException();
    }

    /** Whether the object has a member of this name. */
    public boolean has(String name) {
        throw new UnsupportedOperationException();
    }

    /** The member of this name; a name the object does not have is a ConfigurationException. */
    public JsonValue get(String name) {
        throw new UnsupportedOperationException();
    }

    /** The member names, in order. */
    public Set<String> names() {
        throw new UnsupportedOperationException();
    }

    /** The members. */
    public Map<String, JsonValue> members() {
        throw new UnsupportedOperationException();
    }
}
