package com.watchtower15;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** A JSON array. */
public final class JsonArray extends JsonValue {
    private final List<JsonValue> items;

    private JsonArray(List<JsonValue> items) {
        super(Kind.ARRAY, "");
        this.items = items;
    }

    /** An array holding the given items. */
    public static JsonArray of(List<JsonValue> items) {
        return new JsonArray(Collections.unmodifiableList(new ArrayList<>(items)));
    }

    @Override
    public JsonArray asArray() {
        return this;
    }

    /** The items. */
    public List<JsonValue> items() {
        return items;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof JsonArray a && items.equals(a.items);
    }

    @Override
    public int hashCode() {
        return items.hashCode();
    }
}
