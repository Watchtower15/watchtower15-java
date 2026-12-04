package com.watchtower15.internal;

import com.watchtower15.errors.ConfigurationException;
import org.jspecify.annotations.Nullable;

/** The checks a built object makes of its required members. */
public final class Require {
    private Require() {}

    private static final ThreadLocal<Boolean> READING = ThreadLocal.withInitial(() -> false);

    /**
     * Starts reading a response: a required field the answer lacks is then left unset (a <code>null
     * </code> member) and never an error, since the server may omit what an older or newer API does
     * not send, and the fields it did send stay usable; a wrong type is still refused. Answers the
     * state to give back to {@link #endReading}.
     */
    public static boolean beginReading() {
        boolean before = READING.get();
        READING.set(true);
        return before;
    }

    /** Ends what {@link #beginReading} began. */
    public static void endReading(boolean before) {
        READING.set(before);
    }

    /**
     * A required field: built by a caller, one that is not set is a ConfigurationException naming
     * it; read from an answer, one the answer lacked is left unset.
     */
    @SuppressWarnings("NullAway")
    public static <T> T field(@Nullable T value, String wireName) {
        if (value == null && !READING.get()) {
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
