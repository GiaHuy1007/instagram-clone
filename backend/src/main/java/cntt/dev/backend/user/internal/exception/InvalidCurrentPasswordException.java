package cntt.dev.backend.user.internal.exception;

public class InvalidCurrentPasswordException extends UserException {
    protected InvalidCurrentPasswordException(UserErrorCode userErrorCode) {
        super(userErrorCode);
    }

    protected InvalidCurrentPasswordException(UserErrorCode userErrorCode, String customMessage) {
        super(userErrorCode, customMessage);
    }

    protected InvalidCurrentPasswordException(UserErrorCode userErrorCode, Throwable cause) {
        super(userErrorCode, cause);
    }

    protected InvalidCurrentPasswordException(UserErrorCode userErrorCode, String customMessage, Throwable cause) {
        super(userErrorCode, customMessage, cause);
    }
}
