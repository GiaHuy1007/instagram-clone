package cntt.dev.backend.common.pagination;

import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.Base64;
import java.util.Objects;

@Component
public class Base64JsonCursorCodec implements ICursorCodec {
    private static final int MAX_CURSOR_TOKEN_LENGTH = 2048;

    private final ObjectMapper objectMapper;

    public Base64JsonCursorCodec(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    @Override
    public String encode(Object cursorPayload) {
        Objects.requireNonNull(cursorPayload, "cursorPayload must not be null");
        try {
            byte[] jsonBytes = objectMapper.writeValueAsBytes(cursorPayload);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(jsonBytes);
        } catch (JacksonException ex) {
            throw new IllegalStateException("Failed to encode pagination cursor", ex);
        }
    }

    @Override
    public <T> T decode(String cursorToken, Class<T> targetType) {
        Objects.requireNonNull(targetType, "targetType must not be null");
        if (cursorToken == null || cursorToken.isBlank()) {
            throw new InvalidCursorException("Pagination cursor must not be blank");
        }
        String trimmed = cursorToken.trim();
        if (trimmed.length() > MAX_CURSOR_TOKEN_LENGTH) {
            throw new InvalidCursorException("Pagination cursor exceeds maximum allowed length");
        }

        byte[] decodedBytes;
        try {
            decodedBytes = Base64.getUrlDecoder().decode(trimmed);
        } catch (IllegalArgumentException ex) {
            throw new InvalidCursorException("Invalid pagination cursor encoding", ex);
        }

        try {
            T result = objectMapper.readValue(decodedBytes, targetType);
            if (result == null) {
                throw new InvalidCursorException("Pagination cursor payload is empty");
            }
            return result;
        } catch (JacksonException ex) {
            throw new InvalidCursorException("Malformed pagination cursor payload", ex);
        }
    }
}
