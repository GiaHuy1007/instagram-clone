// 2. PasswordBreachRule.java
package cntt.dev.backend.user.internal.policy;

import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class PasswordBreachRule implements IPasswordPolicyRule {

    private final IBreachedPasswordClient client;

    public PasswordBreachRule(IBreachedPasswordClient client) {
        this.client = Objects.requireNonNull(client, "client must not be null");
    }

    @Override
    public Optional<String> evaluate(String rawPassword, String email) {
        if (rawPassword == null || rawPassword.isBlank()) {
            return Optional.empty();
        }
        if (client.isBreached(rawPassword)) {
            return Optional.of("Password has appeared in a known data breach; please choose another one");
        }
        return Optional.empty();
    }
}