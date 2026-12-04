package com.watchtower15.api;

import com.watchtower15.JsonObject;
import com.watchtower15.errors.WatchTower15Exception;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * One page of a list, on the async surface: the same fields as {@link Page}, the next page a
 * future.
 *
 * @param <T> the type of an item
 */
public final class AsyncPage<T> {
    private final List<T> data;
    private final @Nullable JsonObject meta;
    private final @Nullable Long total;
    private final @Nullable Long currentPage;
    private final @Nullable Long perPage;
    private final @Nullable Long lastPage;
    private final @Nullable String nextCursor;
    private final Source<T> source;

    /** What fetches the pages that follow: the SDK's own. */
    public interface Source<T> {
        /** Completes after the rate limit's reset, or fails when it is too far. */
        CompletableFuture<Void> pace();

        /** The page a time list's cursor names. */
        CompletableFuture<AsyncPage<T>> byCursor(String cursor);

        /** The page of a page list by its number. */
        CompletableFuture<AsyncPage<T>> byPage(long page);
    }

    /** A page the SDK built from an answer. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public AsyncPage(
            List<T> data,
            @Nullable JsonObject meta,
            @Nullable Long total,
            @Nullable Long currentPage,
            @Nullable Long perPage,
            @Nullable Long lastPage,
            @Nullable String nextCursor,
            Source<T> source) {
        this.data = List.copyOf(data);
        this.meta = meta;
        this.total = total;
        this.currentPage = currentPage;
        this.perPage = perPage;
        this.lastPage = lastPage;
        this.nextCursor = nextCursor;
        this.source = source;
    }

    /** The items of this page. */
    public List<T> data() {
        return data;
    }

    /** The page's meta object, when the answer has one. */
    public Optional<JsonObject> meta() {
        return Optional.ofNullable(meta);
    }

    /** The total number of items, when the answer says. */
    public OptionalLong total() {
        return total == null ? OptionalLong.empty() : OptionalLong.of(total);
    }

    /** The number of this page of a page list. */
    public OptionalLong currentPage() {
        return currentPage == null ? OptionalLong.empty() : OptionalLong.of(currentPage);
    }

    /** The items a page of a page list holds. */
    public OptionalLong perPage() {
        return perPage == null ? OptionalLong.empty() : OptionalLong.of(perPage);
    }

    /** The last page of a page list. */
    public OptionalLong lastPage() {
        return lastPage == null ? OptionalLong.empty() : OptionalLong.of(lastPage);
    }

    /** The cursor of the next page of a time list. */
    public Optional<String> nextCursor() {
        return Optional.ofNullable(nextCursor);
    }

    /** Whether another page follows. */
    public boolean hasNextPage() {
        if (nextCursor != null) {
            return true;
        }
        return currentPage != null && lastPage != null && currentPage < lastPage;
    }

    /**
     * The next page; on the last page the future fails with a WatchTower15Exception, and nothing is
     * sent.
     */
    public CompletableFuture<AsyncPage<T>> nextPage() {
        if (!hasNextPage()) {
            return CompletableFuture.failedFuture(
                    new WatchTower15Exception("there is no next page: check hasNextPage() first"));
        }
        String cursor = nextCursor;
        long next = currentPage == null ? 0 : currentPage + 1;
        return source.pace()
                .thenCompose(v -> cursor != null ? source.byCursor(cursor) : source.byPage(next));
    }

    /** The items of this page and of every page after it. */
    public AutoPager<T> autoPager() {
        return consumer -> {
            CompletableFuture<Void> done = new CompletableFuture<>();
            drive(this, consumer, done);
            return done;
        };
    }

    @SuppressWarnings("FutureReturnValueIgnored") // every outcome is routed into `done`
    private static <T> void drive(
            AsyncPage<T> page, Consumer<? super T> consumer, CompletableFuture<Void> done) {
        try {
            page.data.forEach(consumer);
        } catch (RuntimeException e) {
            done.completeExceptionally(e);
            return;
        }
        if (!page.hasNextPage()) {
            done.complete(null);
            return;
        }
        page.nextPage()
                .whenComplete((next, error) -> {
                    if (error != null) {
                        done.completeExceptionally(error);
                    } else {
                        drive(next, consumer, done);
                    }
                });
    }

    /**
     * Every item of every page.
     *
     * @param <T> the type of an item
     */
    public interface AutoPager<T> {
        /**
         * Gives each item to the consumer, fetching the next page only when the current one is used
         * up; the future completes after the last item.
         */
        CompletableFuture<Void> forEach(Consumer<? super T> consumer);
    }
}
