package cntt.dev.backend.user.internal.exception;

import cntt.dev.backend.common.exception.BaseDomainException;

public abstract class UserException extends BaseDomainException {
    protected UserException(UserErrorCode userErrorCode) {
        super(userErrorCode);
    }

    protected UserException(UserErrorCode userErrorCode, String customMessage) {
        super(userErrorCode, customMessage);
    }

    protected UserException(UserErrorCode userErrorCode, Throwable cause) {
        super(userErrorCode, cause);
    }

    protected UserException(UserErrorCode userErrorCode, String customMessage, Throwable cause) {
        super(userErrorCode, customMessage, cause);
    }
}
