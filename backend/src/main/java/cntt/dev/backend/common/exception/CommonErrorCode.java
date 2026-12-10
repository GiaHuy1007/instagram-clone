package cntt.dev.backend.common.exception;

import org.springframework.http.HttpStatus;

public enum CommonErrorCode implements IErrorCode {
    INTERNAL_ERROR("COMMON_INTERNAL_ERROR", "An unexpected error occurred", HttpStatus.INTERNAL_SERVER_ERROR),
    INVALID_REQUEST("COMMON_INVALID_REQUEST", "Invalid request", HttpStatus.BAD_REQUEST),
    VALIDATION_ERROR("COMMON_VALIDATION_ERROR", "Validation failed", HttpStatus.BAD_REQUEST),
    INVALID_REQUEST_BODY("COMMON_INVALID_REQUEST_BODY", "Malformed JSON request or invalid field format", HttpStatus.BAD_REQUEST),
    MISSING_REQUEST_PARAMETER("COMMON_MISSING_PARAMETER", "Required request parameter is missing", HttpStatus.BAD_REQUEST),
    MISSING_REQUEST_HEADER("COMMON_MISSING_HEADER", "Required request header is missing", HttpStatus.BAD_REQUEST),
    TYPE_MISMATCH("COMMON_TYPE_MISMATCH", "Invalid parameter value or type", HttpStatus.BAD_REQUEST),
    RESOURCE_NOT_FOUND("COMMON_RESOURCE_NOT_FOUND", "Resource not found", HttpStatus.NOT_FOUND),
    METHOD_NOT_ALLOWED("COMMON_METHOD_NOT_ALLOWED", "HTTP method is not supported for this endpoint", HttpStatus.METHOD_NOT_ALLOWED),
    UNSUPPORTED_MEDIA_TYPE("COMMON_UNSUPPORTED_MEDIA_TYPE", "Unsupported media type", HttpStatus.UNSUPPORTED_MEDIA_TYPE),
    UNAUTHORIZED("COMMON_UNAUTHORIZED", "Authentication is required", HttpStatus.UNAUTHORIZED),
    ACCESS_DENIED("COMMON_ACCESS_DENIED", "You do not have permission to perform this action", HttpStatus.FORBIDDEN),
    RATE_LIMITED("COMMON_RATE_LIMITED", "Too many requests. Please try again later", HttpStatus.TOO_MANY_REQUESTS),
    DATA_CONFLICT("COMMON_DATA_CONFLICT", "Data conflict occurred", HttpStatus.CONFLICT),
    OPTIMISTIC_LOCK_CONFLICT("COMMON_OPTIMISTIC_LOCK_CONFLICT", "Resource was modified by another request. Please retry", HttpStatus.CONFLICT);

    private final String code;
    private final String defaultMessage;
    private final HttpStatus httpStatus;

    CommonErrorCode(String code, String defaultMessage, HttpStatus httpStatus) {
        this.code = code;
        this.defaultMessage = defaultMessage;
        this.httpStatus = httpStatus;
    }

    @Override
    public String getCode() {
        return this.code;
    }

    @Override
    public HttpStatus getHttpStatus() {
        return this.httpStatus;
    }

    @Override
    public String getDefaultMessage() {
        return this.defaultMessage;
    }
}
