package com.watchtower15.errors;

/** The key lacks a scope (403). */
public class PermissionException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message. */
    public PermissionException(String message) {
        super(message);
    }
}
