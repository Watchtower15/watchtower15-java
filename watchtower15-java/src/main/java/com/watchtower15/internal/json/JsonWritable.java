package com.watchtower15.internal.json;

/** A request class: it writes itself as a JSON object. */
public interface JsonWritable {
    /** Writes the object. */
    void writeJson(JsonWriter out);
}
