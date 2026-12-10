package cntt.dev.backend.common.pagination;

import cntt.dev.backend.common.exception.CommonErrorCode;
import cntt.dev.backend.common.exception.CommonException;

public interface ICursorCodec {

    String encode(Object cursorPayload);

    <T> T decode(String cursorToken, Class<T> targetType);

    final class InvalidCursorException extends CommonException {
        public InvalidCursorException(String message) {
            super(CommonErrorCode.INVALID_REQUEST, message);
        }

        public InvalidCursorException(String message, Throwable cause) {
            super(CommonErrorCode.INVALID_REQUEST, message, cause);
        }
    }
}
