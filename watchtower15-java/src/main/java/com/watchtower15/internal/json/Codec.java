package com.watchtower15.internal.json;

/**
 * Reads and writes one type as JSON.
 *
 * @param <T> the type
 */
public interface Codec<T> {
    /** Reads a value. */
    T read(JsonReader in);

    /** Writes a value. */
    void write(JsonWriter out, T value);
}
