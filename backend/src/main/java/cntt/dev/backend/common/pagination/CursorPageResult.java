package cntt.dev.backend.common.pagination;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

public record CursorPageResult<T>(
        List<T> items,
        String nextCursor,
        boolean hasNext
) {
    public CursorPageResult {
        items = items == null ? List.of() : List.copyOf(items);
    }

    public static <T> CursorPageResult<T> empty() {
        return new CursorPageResult<>(List.of(), null, false);
    }

    public static <T> CursorPageResult<T> of(
            List<T> fetchedItems,
            int requestedLimit,
            Function<T, String> nextCursorExtractor
    ) {
        Objects.requireNonNull(nextCursorExtractor, "nextCursorExtractor must not be null");
        if (fetchedItems == null || fetchedItems.isEmpty() || requestedLimit <= 0) {
            return empty();
        }

        boolean hasMore = fetchedItems.size() > requestedLimit;
        List<T> pageItems = hasMore ? fetchedItems.subList(0, requestedLimit) : fetchedItems;
        String cursor = hasMore ? nextCursorExtractor.apply(pageItems.getLast()) : null;
        return new CursorPageResult<>(pageItems, cursor, hasMore);
    }

    public <R> CursorPageResult<R> map(Function<T, R> mapper) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        return new CursorPageResult<>(items.stream().map(mapper).toList(), nextCursor, hasNext);
    }
}
