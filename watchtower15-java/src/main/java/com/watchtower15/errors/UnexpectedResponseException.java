package com.watchtower15.errors;

import java.util.Optional;

/**
 * An answer the SDK cannot read: an edge or proxy that is not WatchTower15, a redirect, a body that
 * is not what the operation answers.
 */
public class UnexpectedResponseException extends ApiException {
    private static final long serialVersionUID = 1L;

    private final String cfRay;
    private final String contentType;

    /**
     * An exception with a message and no answer to keep (a body that failed to decode, a union that
     * is not an object).
     */
    public UnexpectedResponseException(String message) {
        this(message, new Details());
    }

    /** An exception with a message and what the answer carried. */
    public UnexpectedResponseException(String message, Details details) {
        super(message, details);
        this.cfRay = details.cfRay == null ? "" : details.cfRay;
        this.contentType = details.contentType == null ? "" : details.contentType;
    }

    /** The Cloudflare ray id, when an edge answered. */
    public Optional<String> cfRay() {
        return cfRay.isEmpty() ? Optional.empty() : Optional.of(cfRay);
    }

    /** The content type of the answer. */
    public Optional<String> contentType() {
        return contentType.isEmpty() ? Optional.empty() : Optional.of(contentType);
    }
}
