package com.watchtower15.errors;

/** Payment is required (402). */
public class PaymentRequiredException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message and what the answer carried. */
    public PaymentRequiredException(String message, Details details) {
        super(message, details);
    }
}
