package cntt.dev.backend.user.internal.exception;

public class UserOperationNotAllowedException extends UserException {
    protected UserOperationNotAllowedException(UserErrorCode userErrorCode) {
        super(userErrorCode);
    }

    protected UserOperationNotAllowedException(UserErrorCode userErrorCode, String customMessage) {
        super(userErrorCode, customMessage);
    }

    protected UserOperationNotAllowedException(UserErrorCode userErrorCode, Throwable cause) {
        super(userErrorCode, cause);
    }

    protected UserOperationNotAllowedException(UserErrorCode userErrorCode, String customMessage, Throwable cause) {
        super(userErrorCode, customMessage, cause);
    }
}
