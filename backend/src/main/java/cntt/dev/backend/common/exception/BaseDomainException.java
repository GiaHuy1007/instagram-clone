package cntt.dev.backend.common.exception;

import org.springframework.http.HttpStatus;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public abstract class BaseDomainException extends RuntimeException {
    private final IErrorCode errorCode;
    private final Map<String, Object> metadata;

    protected BaseDomainException(IErrorCode errorCode) {
        this(errorCode, null, null, null);
    }

    protected BaseDomainException(IErrorCode errorCode, String customMessage) {
        this(errorCode, customMessage, null, null);
    }

    protected BaseDomainException(IErrorCode errorCode, Throwable cause) {
        this(errorCode, null, cause, null);
    }

    protected BaseDomainException(IErrorCode errorCode, String customMessage, Throwable cause) {
        this(errorCode, customMessage, cause, null);
    }

    protected BaseDomainException(IErrorCode errorCode, String customMessage, Map<String, Object> metadata) {
        this(errorCode, customMessage, null, metadata);
    }

    protected BaseDomainException(
            IErrorCode errorCode,
            String customMessage,
            Throwable cause,
            Map<String, Object> metadata
    ) {
        super(resolveMessage(errorCode, customMessage), cause);
        this.errorCode = errorCode;
        this.metadata = copyMetadata(metadata);
    }

    private static String resolveMessage(IErrorCode errorCode, String customMessage) {
        Objects.requireNonNull(errorCode, "errorCode must not be null");
        Objects.requireNonNull(errorCode.getCode(), "errorCode.code must not be null");
        Objects.requireNonNull(errorCode.getHttpStatus(), "errorCode.httpStatus must not be null");

        if (customMessage != null && !customMessage.isBlank()) {
            return customMessage;
        }
        return Objects.requireNonNullElse(errorCode.getDefaultMessage(), errorCode.getCode());
    }

    private static Map<String, Object> copyMetadata(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    public IErrorCode getErrorCode() {
        return errorCode;
    }

    public String getCode() {
        return errorCode.getCode();
    }

    public HttpStatus getHttpStatus() {
        return errorCode.getHttpStatus();
    }

    public Map<String, Object> getMetadata() {
        return metadata;
    }
}
