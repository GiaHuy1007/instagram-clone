package cntt.dev.backend.user.internal.exception;

import lombok.Getter;

import java.util.List;

@Getter
public class WeakPasswordException extends UserException {

    private final List<String> violations;

    public WeakPasswordException(List<String> violations) {
        super(
                UserErrorCode.WEAK_PASSWORD,
                violations == null || violations.isEmpty()
                        ? UserErrorCode.WEAK_PASSWORD.getDefaultMessage()
                        : String.join("; ", violations)
        );
        this.violations = violations == null ? List.of() : List.copyOf(violations);
    }
}