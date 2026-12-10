package cntt.dev.backend.user.internal.policy;

import java.util.Optional;

public interface IPasswordPolicyRule {
    Optional<String> evaluate(String rawPassword, String email);
}
