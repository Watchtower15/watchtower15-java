package com.watchtower15.api;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * One page of a list, on the async surface.
 *
 * @param <T> the type of an item
 */
public final class AsyncPage<T> {
    private AsyncPage() {}

    /** The items of this page. */
    public List<T> data() {
        throw new UnsupportedOperationException();
    }

    /** Whether another page follows. */
    public boolean hasNextPage() {
        throw new UnsupportedOperationException();
    }

    /** Fetches the next page. */
    public CompletableFuture<AsyncPage<T>> nextPage() {
        throw new UnsupportedOperationException();
    }

    /** Every item of this page and the pages after it. */
    public AutoPager<T> autoPager() {
        throw new UnsupportedOperationException();
    }

    /**
     * The items of every page.
     *
     * @param <T> the type of an item
     */
    public interface AutoPager<T> {
        /** Calls the consumer for each item; the future completes after the last. */
        CompletableFuture<Void> forEach(Consumer<? super T> consumer);
    }
}
