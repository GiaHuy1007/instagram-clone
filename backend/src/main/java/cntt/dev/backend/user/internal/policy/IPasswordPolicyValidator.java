package cntt.dev.backend.user.internal.policy;

import java.util.Optional;

public interface IPasswordPolicyValidator {
    void validate(String rawPassword, String email);
}
