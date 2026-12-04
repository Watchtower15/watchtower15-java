package com.watchtower15.errors;

import com.watchtower15.JsonValue;
import java.time.Instant;
import java.util.Optional;

/** Too many calls (a 429). */
public class RateLimitException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message and what the answer carried. */
    public RateLimitException(String message, Details details) {
        super(message, details);
    }

    /**
     * When calls may resume, from <code>data.resumes_at</code> (epoch milliseconds, as a number or
     * digits) when the answer has it.
     */
    public Optional<Instant> resumesAt() {
        return problem()
                .flatMap(p -> {
                    if (!p.has("data")
                            || !p.get("data").isObject()
                            || !p.get("data").asObject().has("resumes_at")) {
                        return Optional.empty();
                    }
                    JsonValue at = p.get("data").asObject().get("resumes_at");
                    try {
                        if (at.isNumber()) {
                            return Optional.of(Instant.ofEpochMilli(at.asLong()));
                        }
                        if (at.isString() && at.asString().matches("[0-9]{1,15}")) {
                            return Optional.of(Instant.ofEpochMilli(Long.parseLong(at.asString())));
                        }
                    } catch (ConfigurationException | java.time.DateTimeException e) {
                        return Optional.empty();
                    }
                    return Optional.empty();
                });
    }
}
