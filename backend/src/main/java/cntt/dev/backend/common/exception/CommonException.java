package cntt.dev.backend.common.exception;

import java.util.Map;

public class CommonException extends BaseDomainException {
    public CommonException(CommonErrorCode commonErrorCode) {
        super(commonErrorCode);
    }

    public CommonException(CommonErrorCode commonErrorCode, String customMessage) {
        super(commonErrorCode, customMessage);
    }

    public CommonException(CommonErrorCode commonErrorCode, Throwable cause) {
        super(commonErrorCode, cause);
    }

    public CommonException(CommonErrorCode commonErrorCode, String customMessage, Throwable cause) {
        super(commonErrorCode, customMessage, cause);
    }

    public CommonException(CommonErrorCode commonErrorCode, String customMessage, Map<String, Object> metadata) {
        super(commonErrorCode, customMessage, metadata);
    }

    public CommonException(
            CommonErrorCode commonErrorCode,
            String customMessage,
            Throwable cause,
            Map<String, Object> metadata
    ) {
        super(commonErrorCode, customMessage, cause, metadata);
    }
}
