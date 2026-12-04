package com.watchtower15;

import com.watchtower15.errors.ConfigurationException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** A JSON object: its members in the order they came. */
public final class JsonObject extends JsonValue {
    private final Map<String, JsonValue> members;

    private JsonObject(Map<String, JsonValue> members) {
        super(Kind.OBJECT, "");
        this.members = members;
    }

    /** An object holding the given members, in order. */
    public static JsonObject of(Map<String, JsonValue> members) {
        return new JsonObject(Collections.unmodifiableMap(new LinkedHashMap<>(members)));
    }

    /** The object with no member. */
    public static JsonObject empty() {
        return of(Map.of());
    }

    @Override
    public JsonObject asObject() {
        return this;
    }

    /** Whether the object has a member of this name. */
    public boolean has(String name) {
        return members.containsKey(name);
    }

    /** The member of this name; a name the object does not have is a ConfigurationException. */
    public JsonValue get(String name) {
        JsonValue v = members.get(name);
        if (v == null) {
            throw new ConfigurationException("the object has no member " + name);
        }
        return v;
    }

    /** The member names, in order. */
    public Set<String> names() {
        return members.keySet();
    }

    /** The members. */
    public Map<String, JsonValue> members() {
        return members;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof JsonObject o && members.equals(o.members);
    }

    @Override
    public int hashCode() {
        return members.hashCode();
    }
}
