package com.watchtower15.internal.json;

import com.watchtower15.JsonValue;

/** The streaming reader the codecs read through, over jackson-core. */
public interface JsonReader {
    /** Starts an object. */
    void beginObject();

    /** Ends an object. */
    void endObject();

    /** Starts an array. */
    void beginArray();

    /** Ends an array. */
    void endArray();

    /** Whether the object or array has another member or item. */
    boolean hasNext();

    /** The name of the next member. */
    String nextName();

    /** Skips the next value. */
    void skipValue();

    /** Whether the next value is null. */
    boolean peekNull();

    /** Consumes a null. */
    void nextNull();

    /** The next value as text. */
    String nextString();

    /** The next value as a long. */
    long nextLong();

    /** The next value as a double. */
    double nextDouble();

    /** The next value as a boolean. */
    boolean nextBoolean();

    /** The next value as raw JSON. */
    JsonValue readJsonValue();
}
