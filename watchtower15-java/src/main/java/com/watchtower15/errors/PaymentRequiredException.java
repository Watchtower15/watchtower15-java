package com.watchtower15.errors;

/** Payment is required (402). */
public class PaymentRequiredException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message. */
    public PaymentRequiredException(String message) {
        super(message);
    }
}
