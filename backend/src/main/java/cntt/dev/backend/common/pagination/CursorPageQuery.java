package cntt.dev.backend.common.pagination;

public record CursorPageQuery(String cursor, int limit) {
    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 100;

    public CursorPageQuery {
        cursor = (cursor == null || cursor.isBlank()) ? null : cursor.trim();
        limit = limit <= 0 ? DEFAULT_LIMIT : Math.min(limit, MAX_LIMIT);
    }

    public static CursorPageQuery of(String cursor, Integer limit) {
        return new CursorPageQuery(cursor, limit == null ? DEFAULT_LIMIT : limit);
    }

    public boolean hasCursor() {
        return cursor != null;
    }

    // Fetch one extra row to determine hasNext without running a separate COUNT(*) query
    public int fetchSize() {
        return limit + 1;
    }
}
