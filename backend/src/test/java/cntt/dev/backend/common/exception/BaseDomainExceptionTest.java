package cntt.dev.backend.common.exception;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BaseDomainExceptionTest {

    private static final class TestDomainException extends BaseDomainException {
        TestDomainException(IErrorCode errorCode) {
            super(errorCode);
        }

        TestDomainException(IErrorCode errorCode, String customMessage) {
            super(errorCode, customMessage);
        }

        TestDomainException(IErrorCode errorCode, Throwable cause) {
            super(errorCode, cause);
        }

        TestDomainException(IErrorCode errorCode, String customMessage, Throwable cause) {
            super(errorCode, customMessage, cause);
        }

        TestDomainException(IErrorCode errorCode, String customMessage, Map<String, Object> metadata) {
            super(errorCode, customMessage, metadata);
        }
    }

    @Test
    void constructorWithErrorCodeUsesDefaultMessageAndEmptyMetadata() {
        TestDomainException ex = new TestDomainException(CommonErrorCode.INVALID_REQUEST);

        assertThat(ex.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST);
        assertThat(ex.getCode()).isEqualTo("COMMON_INVALID_REQUEST");
        assertThat(ex.getHttpStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(ex.getMessage()).isEqualTo("Invalid request");
        assertThat(ex.getCause()).isNull();
        assertThat(ex.getMetadata()).isEmpty();
    }

    @Test
    void constructorWithCustomMessageOverridesDefaultWhenNonBlank() {
        TestDomainException ex = new TestDomainException(CommonErrorCode.INVALID_REQUEST, "Custom failure");
        assertThat(ex.getMessage()).isEqualTo("Custom failure");

        TestDomainException blankCustom = new TestDomainException(CommonErrorCode.INVALID_REQUEST, "   ");
        assertThat(blankCustom.getMessage()).isEqualTo("Invalid request");

        TestDomainException nullCustom = new TestDomainException(CommonErrorCode.INVALID_REQUEST, (String) null);
        assertThat(nullCustom.getMessage()).isEqualTo("Invalid request");
    }

    @Test
    void constructorWithCausePreservesDefaultMessageInsteadOfCauseToString() {
        IllegalStateException cause = new IllegalStateException("low-level cause");
        TestDomainException ex = new TestDomainException(CommonErrorCode.DATA_CONFLICT, cause);

        assertThat(ex.getMessage()).isEqualTo("Data conflict occurred");
        assertThat(ex.getCause()).isSameAs(cause);
    }

    @Test
    void constructorWithCustomMessageAndCausePreservesBoth() {
        IllegalStateException cause = new IllegalStateException("root");
        TestDomainException ex = new TestDomainException(CommonErrorCode.DATA_CONFLICT, "Duplicate email", cause);

        assertThat(ex.getMessage()).isEqualTo("Duplicate email");
        assertThat(ex.getCause()).isSameAs(cause);
    }

    @Test
    void constructorDefensivelyCopiesMetadataAsUnmodifiableMap() {
        Map<String, Object> mutable = new HashMap<>();
        mutable.put("retryAfterSeconds", 42L);

        TestDomainException ex = new TestDomainException(CommonErrorCode.RATE_LIMITED, null, mutable);
        mutable.put("mutated", true);

        assertThat(ex.getMetadata()).containsEntry("retryAfterSeconds", 42L);
        assertThat(ex.getMetadata()).doesNotContainKey("mutated");
        assertThatThrownBy(() -> ex.getMetadata().put("x", "y"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void constructorFailsFastWhenErrorCodeOrFieldsAreNull() {
        assertThatThrownBy(() -> new TestDomainException(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("errorCode");

        IErrorCode missingCode = new IErrorCode() {
            @Override
            public String getCode() {
                return null;
            }

            @Override
            public HttpStatus getHttpStatus() {
                return HttpStatus.BAD_REQUEST;
            }

            @Override
            public String getDefaultMessage() {
                return "msg";
            }
        };
        assertThatThrownBy(() -> new TestDomainException(missingCode))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("errorCode.code");

        IErrorCode missingStatus = new IErrorCode() {
            @Override
            public String getCode() {
                return "ERR_CODE";
            }

            @Override
            public HttpStatus getHttpStatus() {
                return null;
            }

            @Override
            public String getDefaultMessage() {
                return "msg";
            }
        };
        assertThatThrownBy(() -> new TestDomainException(missingStatus))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("errorCode.httpStatus");

        IErrorCode missingDefaultMessage = new IErrorCode() {
            @Override
            public String getCode() {
                return "FALLBACK_CODE";
            }

            @Override
            public HttpStatus getHttpStatus() {
                return HttpStatus.BAD_REQUEST;
            }

            @Override
            public String getDefaultMessage() {
                return null;
            }
        };
        TestDomainException fallbackEx = new TestDomainException(missingDefaultMessage);
        assertThat(fallbackEx.getMessage()).isEqualTo("FALLBACK_CODE");
    }

    @Test
    void concreteCommonExceptionExposesErrorCodeStatusAndMetadata() {
        CommonException rateLimited = new CommonException(
                CommonErrorCode.RATE_LIMITED,
                "Slow down",
                Map.of("retryAfterSeconds", 15L)
        );
        assertThat(rateLimited.getErrorCode()).isEqualTo(CommonErrorCode.RATE_LIMITED);
        assertThat(rateLimited.getCode()).isEqualTo("COMMON_RATE_LIMITED");
        assertThat(rateLimited.getHttpStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(rateLimited.getMessage()).isEqualTo("Slow down");
        assertThat(rateLimited.getMetadata()).containsEntry("retryAfterSeconds", 15L);
    }
}
