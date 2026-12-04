package com.watchtower15.errors;

import java.util.Optional;

/** An answer the SDK cannot read. */
public class UnexpectedResponseException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message. */
    public UnexpectedResponseException(String message) {
        super(message);
    }

    /** The Cloudflare ray id, when an edge answered. */
    public Optional<String> cfRay() {
        throw new UnsupportedOperationException();
    }

    /** The content type of the answer. */
    public Optional<String> contentType() {
        throw new UnsupportedOperationException();
    }
}
