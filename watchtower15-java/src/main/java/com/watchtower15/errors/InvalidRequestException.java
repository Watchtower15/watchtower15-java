package com.watchtower15.errors;

import java.util.List;
import java.util.Map;

/** The request failed validation (422). */
public class InvalidRequestException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message. */
    public InvalidRequestException(String message) {
        super(message);
    }

    /** The field errors, by field name. */
    public Map<String, List<String>> errors() {
        throw new UnsupportedOperationException();
    }
}
