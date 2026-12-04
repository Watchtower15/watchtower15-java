package com.watchtower15.internal.json;

import com.fasterxml.jackson.core.JsonGenerator;
import com.watchtower15.JsonArray;
import com.watchtower15.JsonObject;
import com.watchtower15.JsonValue;
import com.watchtower15.errors.ConfigurationException;
import java.io.IOException;
import java.util.Map;

/** The writer the codecs write through, over a jackson-core generator. */
public final class JacksonWriter implements JsonWriter, AutoCloseable {
    private final JsonGenerator generator;

    /** A writer over a generator made by {@link Json}. */
    public JacksonWriter(JsonGenerator generator) {
        this.generator = generator;
    }

    private static ConfigurationException failure(IOException e) {
        return new ConfigurationException(
                "the value cannot be written: " + e.getClass().getSimpleName());
    }

    @Override
    public void beginObject() {
        try {
            generator.writeStartObject();
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public void endObject() {
        try {
            generator.writeEndObject();
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public void beginArray() {
        try {
            generator.writeStartArray();
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public void endArray() {
        try {
            generator.writeEndArray();
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public void name(String name) {
        try {
            generator.writeFieldName(name);
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public void stringValue(String value) {
        try {
            generator.writeString(value);
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public void longValue(long value) {
        try {
            generator.writeNumber(value);
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public void doubleValue(double value) {
        try {
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                throw new ConfigurationException("a JSON number cannot be NaN or infinite");
            }
            generator.writeNumber(value);
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public void booleanValue(boolean value) {
        try {
            generator.writeBoolean(value);
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public void nullValue() {
        try {
            generator.writeNull();
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public void jsonValue(JsonValue value) {
        try {
            switch (value.kind()) {
                case NULL -> generator.writeNull();
                case BOOLEAN -> generator.writeBoolean(value.asBoolean());
                case NUMBER ->
                        generator.writeNumber(new java.math.BigDecimal(value.asNumberText()));
                case STRING -> generator.writeString(value.asString());
                case OBJECT -> {
                    generator.writeStartObject();
                    for (Map.Entry<String, JsonValue> e :
                            ((JsonObject) value).members().entrySet()) {
                        generator.writeFieldName(e.getKey());
                        jsonValue(e.getValue());
                    }
                    generator.writeEndObject();
                }
                case ARRAY -> {
                    generator.writeStartArray();
                    for (JsonValue item : ((JsonArray) value).items()) {
                        jsonValue(item);
                    }
                    generator.writeEndArray();
                }
            }
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public void close() throws IOException {
        generator.close();
    }
}
