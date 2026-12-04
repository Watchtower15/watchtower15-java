package com.watchtower15.errors;

import com.watchtower15.JsonValue;
import java.util.OptionalLong;

/**
 * A plan limit is reached (a 422 <code>limit_reached</code> or <code>held_limit_reached</code>).
 */
public class LimitReachedException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message and what the answer carried. */
    public LimitReachedException(String message, Details details) {
        super(message, details);
    }

    private OptionalLong number(String name) {
        return problem()
                .filter(p -> p.has(name) && p.get(name).isNumber())
                .map(p -> number(p.get(name)))
                .orElse(OptionalLong.empty());
    }

    private static OptionalLong number(JsonValue v) {
        try {
            return OptionalLong.of(v.asLong());
        } catch (ConfigurationException e) {
            return OptionalLong.empty();
        }
    }

    /** The limit. */
    public OptionalLong limit() {
        return number("limit");
    }

    /** What is used. */
    public OptionalLong used() {
        return number("used");
    }
}
