package cntt.dev.backend.common.pagination;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

public record OffsetPageQuery(
        int page,
        int size,
        String sortBy,
        String direction
) {
    public static final int DEFAULT_PAGE = 0;
    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    public OffsetPageQuery {
        page = Math.max(0, page);
        size = size <= 0 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
        sortBy = (sortBy == null || sortBy.isBlank()) ? null : sortBy.trim();
        direction = (direction != null && "ASC".equalsIgnoreCase(direction.trim())) ? "ASC" : "DESC";
    }

    public static OffsetPageQuery of(Integer page, Integer size, String sortBy, String direction) {
        return new OffsetPageQuery(
                page == null ? DEFAULT_PAGE : page,
                size == null ? DEFAULT_SIZE : size,
                sortBy,
                direction
        );
    }

    public Pageable toPageable(String defaultSortBy) {
        String effectiveSort = sortBy != null ? sortBy : defaultSortBy;
        if (effectiveSort == null || effectiveSort.isBlank()) {
            return PageRequest.of(page, size);
        }
        return PageRequest.of(page, size, Sort.by(Sort.Direction.fromString(direction), effectiveSort.trim()));
    }
}
