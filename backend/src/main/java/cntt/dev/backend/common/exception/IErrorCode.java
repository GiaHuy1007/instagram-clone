package cntt.dev.backend.common.exception;

import org.springframework.http.HttpStatus;

public interface IErrorCode {
    String getCode();

    HttpStatus getHttpStatus();

    String getDefaultMessage();
}
