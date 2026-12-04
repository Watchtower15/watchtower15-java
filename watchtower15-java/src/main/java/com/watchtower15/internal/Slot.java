package com.watchtower15.internal;

import java.util.NoSuchElementException;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * A builder member: not set, or set to a value or to null.
 *
 * @param <T> the type of the value
 */
public final class Slot<T> {
    private static final Slot<?> UNSET = new Slot<>(false, null);

    private final boolean set;
    private final @Nullable T value;

    private Slot(boolean set, @Nullable T value) {
        this.set = set;
        this.value = value;
    }

    /** A member that is not set. */
    @SuppressWarnings("unchecked")
    public static <T> Slot<T> unset() {
        return (Slot<T>) UNSET;
    }

    /** A member set to a value, or to null. */
    public static <T> Slot<T> of(@Nullable T value) {
        return new Slot<>(true, value);
    }

    /** Whether the member is set. */
    public boolean isSet() {
        return set;
    }

    /** The value of a member that is set and not null. */
    public T value() {
        if (value == null) {
            throw new NoSuchElementException("the member has no value");
        }
        return value;
    }

    /** The value, or null when the member is not set or set to null. */
    public @Nullable T valueOrNull() {
        return value;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof Slot
                && set == ((Slot<?>) other).set
                && Objects.equals(value, ((Slot<?>) other).value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(set, value);
    }

    @Override
    public String toString() {
        return set ? String.valueOf(value) : "<unset>";
    }
}
