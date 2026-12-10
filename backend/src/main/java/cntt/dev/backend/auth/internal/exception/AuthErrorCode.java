package cntt.dev.backend.auth.internal.exception;

import cntt.dev.backend.common.exception.IErrorCode;
import org.springframework.http.HttpStatus;

public enum AuthErrorCode implements IErrorCode {
    ;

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
