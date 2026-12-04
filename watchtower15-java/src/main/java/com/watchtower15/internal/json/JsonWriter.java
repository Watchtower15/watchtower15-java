package com.watchtower15.internal.json;

import com.watchtower15.JsonValue;

/** The streaming writer the codecs write through, over jackson-core. */
public interface JsonWriter {
    /** Starts an object. */
    void beginObject();

    /** Ends an object. */
    void endObject();

    /** Starts an array. */
    void beginArray();

    /** Ends an array. */
    void endArray();

    /** Writes a member name. */
    void name(String name);

    /** Writes text. */
    void stringValue(String value);

    /** Writes a long. */
    void longValue(long value);

    /** Writes a double. */
    void doubleValue(double value);

    /** Writes a boolean. */
    void booleanValue(boolean value);

    /** Writes null. */
    void nullValue();

    /** Writes raw JSON. */
    void jsonValue(JsonValue value);
}
