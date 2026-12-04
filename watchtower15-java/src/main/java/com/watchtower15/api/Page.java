package com.watchtower15.api;

import com.watchtower15.JsonObject;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.stream.Stream;

/**
 * One page of a list.
 *
 * @param <T> the type of an item
 */
public final class Page<T> {
    private Page() {}

    /** The items of this page. */
    public List<T> data() {
        throw new UnsupportedOperationException();
    }

    /** The page's meta object, when the answer has one. */
    public Optional<JsonObject> meta() {
        throw new UnsupportedOperationException();
    }

    /** The total number of items, when the answer says. */
    public OptionalLong total() {
        throw new UnsupportedOperationException();
    }

    /** The number of this page of a page list. */
    public OptionalLong currentPage() {
        throw new UnsupportedOperationException();
    }

    /** The items a page of a page list holds. */
    public OptionalLong perPage() {
        throw new UnsupportedOperationException();
    }

    /** The last page of a page list. */
    public OptionalLong lastPage() {
        throw new UnsupportedOperationException();
    }

    /** The cursor of the next page of a time list. */
    public Optional<String> nextCursor() {
        throw new UnsupportedOperationException();
    }

    /** Whether another page follows. */
    public boolean hasNextPage() {
        throw new UnsupportedOperationException();
    }

    /** Fetches the next page; on the last page it throws a WatchTower15Exception before sending. */
    public Page<T> nextPage() {
        throw new UnsupportedOperationException();
    }

    /** Every item of this page and the pages after it, fetched as they are used. */
    public AutoPager<T> autoPager() {
        throw new UnsupportedOperationException();
    }

    /**
     * The items of every page.
     *
     * @param <T> the type of an item
     */
    public interface AutoPager<T> extends Iterable<T> {
        /** The items as a stream. */
        Stream<T> stream();
    }
}
