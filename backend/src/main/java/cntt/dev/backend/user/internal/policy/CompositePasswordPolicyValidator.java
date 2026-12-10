package cntt.dev.backend.user.internal.policy;

import cntt.dev.backend.user.internal.exception.WeakPasswordException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class CompositePasswordPolicyValidator implements IPasswordPolicyValidator {

    private final List<IPasswordPolicyRule> rules;

    public CompositePasswordPolicyValidator(List<IPasswordPolicyRule> rules) {
        this.rules = List.copyOf(Objects.requireNonNull(rules, "rules must not be null"));
    }

    @Override
    public void validate(String rawPassword, String email) {
        List<String> violations = rules.stream()
                .map(rule -> rule.evaluate(rawPassword, email))
                .flatMap(Optional::stream)
                .toList();

        if (!violations.isEmpty()) {
            throw new WeakPasswordException(violations);
        }
    }
}