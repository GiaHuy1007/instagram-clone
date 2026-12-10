package cntt.dev.backend.user.internal.exception;

import cntt.dev.backend.common.exception.IErrorCode;
import org.springframework.http.HttpStatus;

public enum UserErrorCode implements IErrorCode {
    WEAK_PASSWORD;

    @Override
    public String getCode() {
        return "";
    }

    @Override
    public HttpStatus getHttpStatus() {
        return null;
    }

    @Override
    public String getDefaultMessage() {
        return "";
    }
}
