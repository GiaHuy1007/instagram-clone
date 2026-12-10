package cntt.dev.backend.common.exception;

import cntt.dev.backend.common.response.ApiResponse;
import cntt.dev.backend.common.response.ValidationErrorDetail;
import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.ServletException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {
    public static final String RETRY_AFTER_METADATA_KEY = "retryAfterSeconds";

    @ExceptionHandler(BaseDomainException.class)
    public ResponseEntity<ApiResponse<Void>> handleBaseDomainException(BaseDomainException ex) {
        if (ex.getHttpStatus().is5xxServerError()) {
            log.error("Domain server error [{}]: {}", ex.getCode(), ex.getMessage(), ex);
        } else {
            log.warn("Domain error [{}]: {}", ex.getCode(), ex.getMessage());
            if (ex.getCause() != null) {
                log.debug("Domain error root cause [{}]", ex.getCode(), ex);
            }
        }

        ResponseEntity.BodyBuilder builder = ResponseEntity.status(ex.getHttpStatus());
        Object retryAfter = ex.getMetadata().get(RETRY_AFTER_METADATA_KEY);
        if (retryAfter instanceof Number number && number.longValue() > 0) {
            builder.header(HttpHeaders.RETRY_AFTER, String.valueOf(number.longValue()));
        }

        return builder.body(ApiResponse.error(ex.getCode(), ex.getMessage()));
    }

    @ExceptionHandler(BindException.class)
    public ResponseEntity<ApiResponse<Void>> handleBindException(BindException ex) {
        List<ValidationErrorDetail> errors = new ArrayList<>();

        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            String message = fieldError.isBindingFailure()
                    ? "Invalid value"
                    : resolveValidationMessage(fieldError.getDefaultMessage());
            errors.add(new ValidationErrorDetail(fieldError.getField(), message));
        }

        for (ObjectError globalError : ex.getBindingResult().getGlobalErrors()) {
            errors.add(new ValidationErrorDetail(
                    globalError.getObjectName(),
                    resolveValidationMessage(globalError.getDefaultMessage())
            ));
        }

        log.warn("Request binding/validation failed: {} error(s)", errors.size());
        return validationErrorResponse(errors);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiResponse<Void>> handleHandlerMethodValidation(
            HandlerMethodValidationException ex
    ) {
        if (ex.isForReturnValue()) {
            log.error("Controller return value validation failed", ex);
            return errorResponse(CommonErrorCode.INTERNAL_ERROR);
        }

        List<ValidationErrorDetail> errors = new ArrayList<>();

        for (ParameterValidationResult result : ex.getParameterValidationResults()) {
            if (result instanceof ParameterErrors parameterErrors) {
                boolean hasContainer = parameterErrors.getContainerIndex() != null
                        || parameterErrors.getContainerKey() != null;
                String prefix = hasContainer ? resolveParameterName(parameterErrors) : "";

                for (FieldError fieldError : parameterErrors.getFieldErrors()) {
                    String key = prefix.isEmpty() ? fieldError.getField() : prefix + "." + fieldError.getField();
                    String message = fieldError.isBindingFailure()
                            ? "Invalid value"
                            : resolveValidationMessage(fieldError.getDefaultMessage());
                    errors.add(new ValidationErrorDetail(key, message));
                }

                for (ObjectError globalError : parameterErrors.getGlobalErrors()) {
                    String key = prefix.isEmpty() ? globalError.getObjectName() : prefix;
                    errors.add(new ValidationErrorDetail(
                            key,
                            resolveValidationMessage(globalError.getDefaultMessage())
                    ));
                }
            } else {
                String key = resolveParameterName(result);
                for (MessageSourceResolvable resolvable : result.getResolvableErrors()) {
                    errors.add(new ValidationErrorDetail(key, resolveValidationMessage(resolvable.getDefaultMessage())));
                }
            }
        }

        for (MessageSourceResolvable error : ex.getCrossParameterValidationResults()) {
            errors.add(new ValidationErrorDetail("request", resolveValidationMessage(error.getDefaultMessage())));
        }

        log.warn("Handler method validation failed: {} error(s)", errors.size());
        return validationErrorResponse(errors);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraintViolation(
            ConstraintViolationException ex
    ) {
        List<ValidationErrorDetail> errors = new ArrayList<>();
        for (ConstraintViolation<?> violation : ex.getConstraintViolations()) {
            String field = extractViolationPath(violation.getPropertyPath());
            errors.add(new ValidationErrorDetail(field, resolveValidationMessage(violation.getMessage())));
        }

        log.warn("Constraint violation: {} error(s)", errors.size());
        return validationErrorResponse(errors);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleHttpMessageNotReadable(HttpMessageNotReadableException ex) {
        log.warn("Malformed request body: {}", ex.getMessage());
        return errorResponse(CommonErrorCode.INVALID_REQUEST_BODY);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingServletRequestParameter(
            MissingServletRequestParameterException ex
    ) {
        log.warn("Missing request parameter '{}'", ex.getParameterName());
        return ResponseEntity.status(CommonErrorCode.MISSING_REQUEST_PARAMETER.getHttpStatus())
                .body(ApiResponse.error(
                        CommonErrorCode.MISSING_REQUEST_PARAMETER.getCode(),
                        "Required request parameter '" + ex.getParameterName() + "' is missing"
                ));
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingRequestHeader(MissingRequestHeaderException ex) {
        log.warn("Missing request header '{}'", ex.getHeaderName());
        return ResponseEntity.status(CommonErrorCode.MISSING_REQUEST_HEADER.getHttpStatus())
                .body(ApiResponse.error(
                        CommonErrorCode.MISSING_REQUEST_HEADER.getCode(),
                        "Required request header '" + ex.getHeaderName() + "' is missing"
                ));
    }

    @ExceptionHandler(ServletRequestBindingException.class)
    public ResponseEntity<ApiResponse<Void>> handleServletRequestBinding(ServletRequestBindingException ex) {
        log.warn("Request binding failed: {}", ex.getMessage());
        return errorResponse(CommonErrorCode.INVALID_REQUEST);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodArgumentTypeMismatch(MethodArgumentTypeMismatchException ex) {
        log.warn("Type mismatch for parameter '{}'", ex.getName());
        return ResponseEntity.status(CommonErrorCode.TYPE_MISMATCH.getHttpStatus())
                .body(ApiResponse.error(
                        CommonErrorCode.TYPE_MISMATCH.getCode(),
                        "Invalid value for parameter '" + ex.getName() + "'"
                ));
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<ApiResponse<Void>> handleNotFound(ServletException ex) {
        log.warn("Resource not found: {}", ex.getMessage());
        return errorResponse(CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
        log.warn("HTTP method '{}' not supported", ex.getMethod());
        return ResponseEntity.status(CommonErrorCode.METHOD_NOT_ALLOWED.getHttpStatus())
                .headers(ex.getHeaders())
                .body(ApiResponse.error(
                        CommonErrorCode.METHOD_NOT_ALLOWED.getCode(),
                        "HTTP method '" + ex.getMethod() + "' is not supported for this endpoint"
                ));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex) {
        log.warn("Unsupported media type: {}", ex.getContentType());
        return ResponseEntity.status(CommonErrorCode.UNSUPPORTED_MEDIA_TYPE.getHttpStatus())
                .headers(ex.getHeaders())
                .body(ApiResponse.error(
                        CommonErrorCode.UNSUPPORTED_MEDIA_TYPE.getCode(),
                        CommonErrorCode.UNSUPPORTED_MEDIA_TYPE.getDefaultMessage()
                ));
    }

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<Void> handleMediaTypeNotAcceptable(HttpMediaTypeNotAcceptableException ex) {
        log.warn("Not acceptable media type: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).build();
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiResponse<Void>> handleAuthentication(AuthenticationException ex) {
        log.warn("Authentication failed: {}", ex.getMessage());
        return errorResponse(CommonErrorCode.UNAUTHORIZED);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleAccessDenied(AccessDeniedException ex) {
        log.warn("Access denied: {}", ex.getMessage());
        return errorResponse(CommonErrorCode.ACCESS_DENIED);
    }

    @ExceptionHandler({OptimisticLockingFailureException.class, OptimisticLockException.class})
    public ResponseEntity<ApiResponse<Void>> handleOptimisticLock(RuntimeException ex) {
        log.warn("Optimistic lock conflict: {}", ex.getMessage());
        return errorResponse(CommonErrorCode.OPTIMISTIC_LOCK_CONFLICT);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleDataIntegrityViolation(DataIntegrityViolationException ex) {
        log.warn("Data integrity violation", ex);
        return errorResponse(CommonErrorCode.DATA_CONFLICT);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiResponse<Void>> handleResponseStatus(ResponseStatusException ex) {
        HttpStatusCode statusCode = ex.getStatusCode();
        if (statusCode.is5xxServerError()) {
            log.error("Server ResponseStatusException [{}]", statusCode.value(), ex);
            return errorResponse(CommonErrorCode.INTERNAL_ERROR);
        }

        CommonErrorCode mappedCode = mapClientStatusToErrorCode(statusCode.value());
        String reason = ex.getReason();
        String message = (reason != null && !reason.isBlank()) ? reason : mappedCode.getDefaultMessage();

        log.warn("ResponseStatusException [{}]: {}", statusCode.value(), message);
        return ResponseEntity.status(statusCode)
                .headers(ex.getHeaders())
                .body(ApiResponse.error(mappedCode.getCode(), message));
    }

    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public ResponseEntity<Void> handleAsyncRequestNotUsable(AsyncRequestNotUsableException ex) {
        log.debug("Client disconnected before response completed: {}", ex.getMessage());
        return null;
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnhandledException(Exception ex) {
        log.error("Unhandled exception", ex);
        return errorResponse(CommonErrorCode.INTERNAL_ERROR);
    }

    private ResponseEntity<ApiResponse<Void>> errorResponse(CommonErrorCode errorCode) {
        return ResponseEntity.status(errorCode.getHttpStatus())
                .body(ApiResponse.error(errorCode.getCode(), errorCode.getDefaultMessage()));
    }

    private ResponseEntity<ApiResponse<Void>> validationErrorResponse(List<ValidationErrorDetail> errors) {
        return ResponseEntity.status(CommonErrorCode.VALIDATION_ERROR.getHttpStatus())
                .body(ApiResponse.error(
                        CommonErrorCode.VALIDATION_ERROR.getCode(),
                        CommonErrorCode.VALIDATION_ERROR.getDefaultMessage(),
                        errors
                ));
    }

    private static String resolveValidationMessage(String defaultMessage) {
        return (defaultMessage != null && !defaultMessage.isBlank()) ? defaultMessage : "Invalid value";
    }

    private static String resolveParameterName(ParameterValidationResult result) {
        MethodParameter param = result.getMethodParameter();
        String name = param.getParameterName();
        if (name == null || name.isBlank()) {
            name = "arg" + param.getParameterIndex();
        }
        if (result.getContainerIndex() != null) {
            return name + "[" + result.getContainerIndex() + "]";
        }
        if (result.getContainerKey() != null) {
            return name + "[" + result.getContainerKey() + "]";
        }
        return name;
    }

    private static String extractViolationPath(Path propertyPath) {
        if (propertyPath == null) {
            return "request";
        }
        StringBuilder pathBuilder = new StringBuilder();
        for (Path.Node node : propertyPath) {
            ElementKind kind = node.getKind();
            if (kind == ElementKind.METHOD || kind == ElementKind.CONSTRUCTOR || kind == ElementKind.RETURN_VALUE) {
                continue;
            }
            String nodeText = node.toString();
            if (nodeText != null && !nodeText.isBlank()) {
                if (!pathBuilder.isEmpty()) {
                    pathBuilder.append('.');
                }
                pathBuilder.append(nodeText);
            }
        }
        if (!pathBuilder.isEmpty()) {
            return pathBuilder.toString();
        }
        String raw = propertyPath.toString();
        return raw.isBlank() ? "request" : raw;
    }

    private static CommonErrorCode mapClientStatusToErrorCode(int statusValue) {
        return switch (statusValue) {
            case 401 -> CommonErrorCode.UNAUTHORIZED;
            case 403 -> CommonErrorCode.ACCESS_DENIED;
            case 404 -> CommonErrorCode.RESOURCE_NOT_FOUND;
            case 405 -> CommonErrorCode.METHOD_NOT_ALLOWED;
            case 409 -> CommonErrorCode.DATA_CONFLICT;
            case 415 -> CommonErrorCode.UNSUPPORTED_MEDIA_TYPE;
            case 429 -> CommonErrorCode.RATE_LIMITED;
            default -> CommonErrorCode.INVALID_REQUEST;
        };
    }
}
