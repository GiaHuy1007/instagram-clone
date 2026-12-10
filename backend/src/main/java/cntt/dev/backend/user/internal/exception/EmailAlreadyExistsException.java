package cntt.dev.backend.user.internal.exception;

public class EmailAlreadyExistsException extends  UserException {
    protected EmailAlreadyExistsException(UserErrorCode userErrorCode) {
        super(userErrorCode);
    }

    protected EmailAlreadyExistsException(UserErrorCode userErrorCode, String customMessage) {
        super(userErrorCode, customMessage);
    }

    protected EmailAlreadyExistsException(UserErrorCode userErrorCode, Throwable cause) {
        super(userErrorCode, cause);
    }

    protected EmailAlreadyExistsException(UserErrorCode userErrorCode, String customMessage, Throwable cause) {
        super(userErrorCode, customMessage, cause);
    }
}
