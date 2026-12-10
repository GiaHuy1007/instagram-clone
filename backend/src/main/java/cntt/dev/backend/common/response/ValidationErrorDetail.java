package cntt.dev.backend.common.response;

import java.util.Objects;

public record ValidationErrorDetail(
        String field,
        String message
) {
    public ValidationErrorDetail {
        field = (field == null || field.isBlank()) ? "request" : field.trim();
        message = Objects.requireNonNullElse(message, "Invalid value");
    }
}
