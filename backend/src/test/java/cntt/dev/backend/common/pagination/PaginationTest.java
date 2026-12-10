package cntt.dev.backend.common.pagination;

import cntt.dev.backend.common.exception.CommonErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaginationTest {

    private final Base64JsonCursorCodec codec = new Base64JsonCursorCodec(new ObjectMapper());

    @Test
    void codecRoundTripsUrlSafeCursorWithoutPadding() {
        SampleCursor original = new SampleCursor(
                Instant.parse("2026-12-06T14:00:00Z"),
                UUID.fromString("0193a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5b")
        );

        String token = codec.encode(original);
        assertFalse(token.contains("+"));
        assertFalse(token.contains("/"));
        assertFalse(token.contains("="));

        SampleCursor decoded = codec.decode(token, SampleCursor.class);
        assertEquals(original, decoded);
    }

    @Test
    void codecRejectsMalformedOrOversizedCursorsWith400DomainException() {
        ICursorCodec.InvalidCursorException blankEx = assertThrows(
                ICursorCodec.InvalidCursorException.class,
                () -> codec.decode("   ", SampleCursor.class)
        );
        assertEquals(CommonErrorCode.INVALID_REQUEST.getCode(), blankEx.getCode());
        assertEquals(HttpStatus.BAD_REQUEST, blankEx.getHttpStatus());

        assertThrows(ICursorCodec.InvalidCursorException.class, () -> codec.decode("!!!invalid!!!", SampleCursor.class));

        String badJson = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("not-json".getBytes(StandardCharsets.UTF_8));
        assertThrows(ICursorCodec.InvalidCursorException.class, () -> codec.decode(badJson, SampleCursor.class));

        String oversized = "a".repeat(2049);
        assertThrows(ICursorCodec.InvalidCursorException.class, () -> codec.decode(oversized, SampleCursor.class));
    }

    @Test
    void cursorPageQueryClampsBoundsAndNormalizesBlankCursor() {
        CursorPageQuery defaults = CursorPageQuery.of("   ", null);
        assertNull(defaults.cursor());
        assertFalse(defaults.hasCursor());
        assertEquals(CursorPageQuery.DEFAULT_LIMIT, defaults.limit());
        assertEquals(CursorPageQuery.DEFAULT_LIMIT + 1, defaults.fetchSize());

        CursorPageQuery clampedMax = CursorPageQuery.of(" abc ", 5000);
        assertEquals("abc", clampedMax.cursor());
        assertTrue(clampedMax.hasCursor());
        assertEquals(CursorPageQuery.MAX_LIMIT, clampedMax.limit());
    }

    @Test
    void cursorPageResultSlicesExtraRowAndMapsItems() {
        CursorPageResult<String> hasMore = CursorPageResult.of(List.of("a", "b", "c"), 2, item -> "cursor-" + item);
        assertEquals(List.of("a", "b"), hasMore.items());
        assertTrue(hasMore.hasNext());
        assertEquals("cursor-b", hasMore.nextCursor());

        CursorPageResult<String> mapped = hasMore.map(String::toUpperCase);
        assertEquals(List.of("A", "B"), mapped.items());
        assertEquals("cursor-b", mapped.nextCursor());
        assertTrue(mapped.hasNext());

        CursorPageResult<String> lastPage = CursorPageResult.of(List.of("x", "y"), 2, item -> "cursor-" + item);
        assertEquals(List.of("x", "y"), lastPage.items());
        assertFalse(lastPage.hasNext());
        assertNull(lastPage.nextCursor());
    }

    @Test
    void offsetPageQueryAndResultClampAndConvertSpringPage() {
        OffsetPageQuery query = OffsetPageQuery.of(-3, 999, " ", "asc");
        assertEquals(0, query.page());
        assertEquals(OffsetPageQuery.MAX_SIZE, query.size());
        assertNull(query.sortBy());
        assertEquals("ASC", query.direction());

        Pageable pageable = query.toPageable("createdAt");
        assertEquals(0, pageable.getPageNumber());
        assertEquals(100, pageable.getPageSize());
        assertEquals(Sort.Direction.ASC, pageable.getSort().getOrderFor("createdAt").getDirection());

        OffsetPageResult<Integer> result = OffsetPageResult.from(new PageImpl<>(List.of(1, 2), Pageable.ofSize(2), 5));
        assertEquals(List.of(1, 2), result.items());
        assertEquals(5, result.totalElements());
        assertEquals(3, result.totalPages());
        assertTrue(result.hasNext());
        assertFalse(result.hasPrevious());
        assertEquals(List.of("1", "2"), result.map(String::valueOf).items());
    }

    record SampleCursor(Instant createdAt, UUID id) {
    }
}
