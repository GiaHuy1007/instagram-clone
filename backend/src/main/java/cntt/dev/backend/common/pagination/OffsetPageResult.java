package cntt.dev.backend.common.pagination;

import org.springframework.data.domain.Page;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

public record OffsetPageResult<T>(
        List<T> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext,
        boolean hasPrevious
) {
    public OffsetPageResult {
        items = items == null ? List.of() : List.copyOf(items);
    }

    public static <T> OffsetPageResult<T> from(Page<T> springPage) {
        Objects.requireNonNull(springPage, "springPage must not be null");
        return new OffsetPageResult<>(
                springPage.getContent(),
                springPage.getNumber(),
                springPage.getSize(),
                springPage.getTotalElements(),
                springPage.getTotalPages(),
                springPage.hasNext(),
                springPage.hasPrevious()
        );
    }

    public <R> OffsetPageResult<R> map(Function<T, R> mapper) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        return new OffsetPageResult<>(
                items.stream().map(mapper).toList(),
                page,
                size,
                totalElements,
                totalPages,
                hasNext,
                hasPrevious
        );
    }
}
