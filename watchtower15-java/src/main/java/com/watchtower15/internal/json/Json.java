package com.watchtower15.internal.json;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.watchtower15.JsonValue;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.errors.UnexpectedResponseException;
import java.io.IOException;
import java.io.StringWriter;

/**
 * The SDK's own JSON factory, with its own bounds: an application's process-wide constraints change
 * nothing here.
 */
public final class Json {
    /** The deepest nesting read. */
    public static final int MAX_NESTING_DEPTH = 1_000;

    /** The longest number read, in characters. */
    public static final int MAX_NUMBER_LENGTH = 1_000;

    /** The longest string read, in characters. */
    public static final int MAX_STRING_LENGTH = 16_777_216;

    private static final JsonFactory FACTORY =
            JsonFactory.builder()
                    .streamReadConstraints(
                            StreamReadConstraints.builder()
                                    .maxNestingDepth(MAX_NESTING_DEPTH)
                                    .maxNumberLength(MAX_NUMBER_LENGTH)
                                    .maxStringLength(MAX_STRING_LENGTH)
                                    .build())
                    .build();

    private Json() {}

    /** A parser over bytes. */
    public static JsonParser parser(byte[] bytes) throws IOException {
        return FACTORY.createParser(bytes);
    }

    /** A parser over text. */
    public static JsonParser parser(String text) throws IOException {
        return FACTORY.createParser(text);
    }

    /** A generator into a writer. */
    public static JsonGenerator generator(java.io.Writer writer) throws IOException {
        return FACTORY.createGenerator(writer);
    }

    /**
     * The bytes of a body, read through a codec; anything the codec or the bounds refuse is an
     * UnexpectedResponseException.
     */
    public static <T> T read(Codec<T> codec, byte[] bytes) {
        try (JacksonReader in = new JacksonReader(parser(bytes))) {
            T value = codec.read(in);
            in.expectEnd();
            return value;
        } catch (IOException e) {
            throw new UnexpectedResponseException(
                    "the body is not valid JSON within the SDK's bounds: "
                            + e.getClass().getSimpleName());
        }
    }

    /** Parses one JSON value from text; text that is not one is a ConfigurationException. */
    public static JsonValue parse(String text) {
        try (JacksonReader in = new JacksonReader(parser(text))) {
            JsonValue value = in.readJsonValue();
            in.expectEnd();
            return value;
        } catch (IOException | UnexpectedResponseException e) {
            throw new ConfigurationException("not a JSON value within the SDK's bounds");
        }
    }

    /** The JSON text of a value. */
    public static String write(JsonValue value) {
        StringWriter out = new StringWriter();
        try (JacksonWriter w = new JacksonWriter(generator(out))) {
            w.jsonValue(value);
        } catch (IOException e) {
            throw new ConfigurationException("the value cannot be written");
        }
        return out.toString();
    }
}
