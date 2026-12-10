package cntt.dev.backend.user.internal.exception;

public class UserNotFoundException extends UserException {
    protected UserNotFoundException(UserErrorCode userErrorCode) {
        super(userErrorCode);
    }

    protected UserNotFoundException(UserErrorCode userErrorCode, String customMessage) {
        super(userErrorCode, customMessage);
    }

    protected UserNotFoundException(UserErrorCode userErrorCode, Throwable cause) {
        super(userErrorCode, cause);
    }

    protected UserNotFoundException(UserErrorCode userErrorCode, String customMessage, Throwable cause) {
        super(userErrorCode, customMessage, cause);
    }
}
