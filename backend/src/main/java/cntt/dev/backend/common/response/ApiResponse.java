package cntt.dev.backend.common.response;

import cntt.dev.backend.common.web.CorrelationTraceFilter;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;

import java.time.Instant;
import java.util.List;

/**
 * Khung phản hồi JSON thống nhất cho toàn bộ REST API.
 */
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(
        boolean success,
        String code,
        String message,
        T data,
        List<ValidationErrorDetail> errors,
        String traceId,
        Instant timestamp
) {
    public ApiResponse {
        errors = (errors == null || errors.isEmpty()) ? null : List.copyOf(errors);
    }

    public static ApiResponse<Void> ok() {
        return new ApiResponse<>(true, "SUCCESS", null, null, null, currentTraceId(), Instant.now());
    }

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, "SUCCESS", null, data, null, currentTraceId(), Instant.now());
    }

    public static <T> ApiResponse<T> ok(String message, T data) {
        return new ApiResponse<>(true, "SUCCESS", message, data, null, currentTraceId(), Instant.now());
    }

    public static ApiResponse<Void> okMessage(String message) {
        return new ApiResponse<>(true, "SUCCESS", message, null, null, currentTraceId(), Instant.now());
    }

    public static <T> ApiResponse<T> created(T data) {
        return new ApiResponse<>(true, "CREATED", null, data, null, currentTraceId(), Instant.now());
    }

    public static <T> ApiResponse<T> created(String message, T data) {
        return new ApiResponse<>(true, "CREATED", message, data, null, currentTraceId(), Instant.now());
    }

    public static ApiResponse<Void> error(String code, String message) {
        return new ApiResponse<>(false, code, message, null, null, currentTraceId(), Instant.now());
    }

    public static ApiResponse<Void> error(String code, String message, List<ValidationErrorDetail> errors) {
        return new ApiResponse<>(false, code, message, null, errors, currentTraceId(), Instant.now());
    }

    private static String currentTraceId() {
        return CorrelationTraceFilter.currentTraceIdOrNull();
    }
}
