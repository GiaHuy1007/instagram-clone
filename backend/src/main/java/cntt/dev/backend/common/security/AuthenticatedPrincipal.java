package cntt.dev.backend.common.security;

import java.security.Principal;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

public record AuthenticatedPrincipal(
        String userId,
        String sessionId,
        String username,
        Set<String> roles
) implements Principal {

    public AuthenticatedPrincipal {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(sessionId, "sessionId must not be null");
        if (userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        if (sessionId.isBlank()) {
            throw new IllegalArgumentException("sessionId must not be blank");
        }
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("username must not be null or blank");
        }
        userId = userId.trim();
        sessionId = sessionId.trim();
        username = username.trim();
        roles = roles == null
                ? Set.of()
                : roles.stream()
                        .filter(role -> role != null && !role.isBlank())
                        .map(AuthenticatedPrincipal::normalizeRole)
                        .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public String getName() {
        return userId;
    }

    public boolean hasRole(String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            return false;
        }
        return roles.contains(normalizeRole(roleCode));
    }

    private static String normalizeRole(String roleCode) {
        String normalized = roleCode.trim().toUpperCase(Locale.ROOT);
        return normalized.startsWith("ROLE_") ? normalized.substring("ROLE_".length()) : normalized;
    }
}
