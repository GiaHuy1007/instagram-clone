package cntt.dev.backend.user.internal.policy;

import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class PasswordComplexityRule implements IPasswordPolicyRule {

    private static final int MIN_LENGTH = 8;

    @Override
    public Optional<String> evaluate(String rawPassword, String email) {
        if (rawPassword == null || rawPassword.length() < MIN_LENGTH) {
            return Optional.of("Password must be at least " + MIN_LENGTH + " characters long");
        }

        boolean hasUpper = false;
        boolean hasLower = false;
        boolean hasDigit = false;
        boolean hasSpecial = false;

        for (char c : rawPassword.toCharArray()) {
            if (Character.isUpperCase(c)) hasUpper = true;
            else if (Character.isLowerCase(c)) hasLower = true;
            else if (Character.isDigit(c)) hasDigit = true;
            else hasSpecial = true;
        }

        if (!hasUpper || !hasLower || !hasDigit || !hasSpecial) {
            return Optional.of("Password must contain uppercase, lowercase, digit, and special character");
        }

        if (email != null && email.contains("@")) {
            String localPart = email.substring(0, email.indexOf('@')).toLowerCase();
            if (localPart.length() >= 3 && rawPassword.toLowerCase().contains(localPart)) {
                return Optional.of("Password must not contain your email username");
            }
        }

        return Optional.empty();
    }
}