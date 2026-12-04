package com.watchtower15.api;

import com.watchtower15.JsonObject;
import com.watchtower15.errors.WatchTower15Exception;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.jspecify.annotations.Nullable;

/**
 * One page of a list. A page list answers <code>current_page</code>, <code>per_page</code> and
 * <code>last_page</code> and is followed by <code>page</code>; a time list answers <code>
 * next_cursor</code> and is followed by <code>cursor</code>.
 *
 * @param <T> the type of an item
 */
public final class Page<T> {
    private final List<T> data;
    private final @Nullable JsonObject meta;
    private final @Nullable Long total;
    private final @Nullable Long currentPage;
    private final @Nullable Long perPage;
    private final @Nullable Long lastPage;
    private final @Nullable String nextCursor;
    private final Source<T> source;

    /** What fetches the pages that follow: the SDK's own, never an application's. */
    public interface Source<T> {
        /** Waits for the rate limit's reset, or throws when it is too far, before a fetch. */
        void pace();

        /** The page a time list's cursor names. */
        Page<T> byCursor(String cursor);

        /** The page of a page list by its number. */
        Page<T> byPage(long page);
    }

    /** A page the SDK built from an answer. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public Page(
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

    /** Fetches the next page; on the last page it throws a WatchTower15Exception before sending. */
    public Page<T> nextPage() {
        if (!hasNextPage()) {
            throw new WatchTower15Exception("there is no next page: check hasNextPage() first");
        }
        source.pace();
        if (nextCursor != null) {
            return source.byCursor(nextCursor);
        }
        return source.byPage(java.util.Objects.requireNonNull(currentPage) + 1);
    }

    /** The items of this page and of every page after it, fetched one page at a time. */
    public AutoPager<T> autoPager() {
        return new AutoPager<>() {
            @Override
            public Iterator<T> iterator() {
                return new Iterator<>() {
                    private Page<T> page = Page.this;
                    private Iterator<T> items = page.data.iterator();

                    @Override
                    public boolean hasNext() {
                        while (!items.hasNext()) {
                            if (!page.hasNextPage()) {
                                return false;
                            }
                            page = page.nextPage();
                            items = page.data.iterator();
                        }
                        return true;
                    }

                    @Override
                    public T next() {
                        if (!hasNext()) {
                            throw new NoSuchElementException();
                        }
                        return items.next();
                    }
                };
            }

            @Override
            public Stream<T> stream() {
                return StreamSupport.stream(
                        Spliterators.spliteratorUnknownSize(iterator(), Spliterator.ORDERED),
                        false);
            }
        };
    }

    /**
     * The items of every page.
     *
     * @param <T> the type of an item
     */
    public interface AutoPager<T> extends Iterable<T> {
        /** The items as a stream; a page is fetched only when the one before is used up. */
        Stream<T> stream();
    }
}
