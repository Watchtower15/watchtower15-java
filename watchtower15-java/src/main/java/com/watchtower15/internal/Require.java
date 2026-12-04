package com.watchtower15.internal;

import com.watchtower15.errors.ConfigurationException;
import org.jspecify.annotations.Nullable;

/** The checks a built object makes of its required members. */
public final class Require {
    private Require() {}

    /**
     * A required response field: a field the answer lacked is an UnexpectedResponseException's
     * cause, here a ConfigurationException naming it.
     */
    public static <T> T field(@Nullable T value, String wireName) {
        if (value == null) {
            throw new ConfigurationException("the required field " + wireName + " is not set");
        }
        return value;
    }

    /** A required request member: it must be set. */
    public static <T> Slot<T> set(Slot<T> slot, String wireName) {
        if (!slot.isSet()) {
            throw new ConfigurationException("the required member " + wireName + " is not set");
        }
        return slot;
    }
}
