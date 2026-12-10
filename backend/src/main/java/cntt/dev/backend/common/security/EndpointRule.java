package cntt.dev.backend.common.security;

import org.springframework.http.HttpMethod;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

public record EndpointRule(
        HttpMethod method,
        String pattern,
        Set<String> requiredRoles
) {

    public EndpointRule {
        if (pattern == null || pattern.isBlank()) {
            throw new IllegalArgumentException("pattern must not be null or blank");
        }
        pattern = pattern.trim();
        requiredRoles = requiredRoles == null
                ? Set.of()
                : requiredRoles.stream()
                        .filter(role -> role != null && !role.isBlank())
                        .map(EndpointRule::normalizeRole)
                        .collect(Collectors.toUnmodifiableSet());
    }

    public static EndpointRule permitAll(String pattern) {
        return new EndpointRule(null, pattern, Set.of());
    }

    public static EndpointRule permitAll(HttpMethod method, String pattern) {
        return new EndpointRule(method, pattern, Set.of());
    }

    public static EndpointRule requireAnyRole(String pattern, String... roles) {
        return requireAnyRole(null, pattern, roles);
    }

    public static EndpointRule requireAnyRole(HttpMethod method, String pattern, String... roles) {
        Set<String> normalized = roles == null
                ? Set.of()
                : Arrays.stream(roles)
                        .filter(role -> role != null && !role.isBlank())
                        .map(EndpointRule::normalizeRole)
                        .collect(Collectors.toUnmodifiableSet());
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("At least one required role must be specified");
        }
        return new EndpointRule(method, pattern, normalized);
    }

    public boolean isPublic() {
        return requiredRoles.isEmpty();
    }

    private static String normalizeRole(String role) {
        String normalized = role.trim().toUpperCase(Locale.ROOT);
        return normalized.startsWith("ROLE_") ? normalized.substring("ROLE_".length()) : normalized;
    }
}
