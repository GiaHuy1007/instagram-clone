package cntt.dev.backend.common.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommonSecurityContractsTest {

    @Test
    void authenticatedPrincipalNormalizesRolesAndValidatesRequiredFields() {
        String userId = UUID.randomUUID().toString();
        String sessionId = UUID.randomUUID().toString();
        AuthenticatedPrincipal principal = new AuthenticatedPrincipal(
                userId,
                sessionId,
                " giahuy ",
                Set.of("role_admin", " user ")
        );

        assertEquals(userId, principal.getName());
        assertEquals("giahuy", principal.username());
        assertEquals(Set.of("ADMIN", "USER"), principal.roles());
        assertTrue(principal.hasRole("admin"));
        assertTrue(principal.hasRole("ROLE_ADMIN"));
        assertFalse(principal.hasRole("MODERATOR"));
        assertThrows(UnsupportedOperationException.class, () -> principal.roles().add("HACKER"));

        assertThrows(NullPointerException.class, () -> new AuthenticatedPrincipal(null, sessionId, "u", Set.of()));
        assertThrows(NullPointerException.class, () -> new AuthenticatedPrincipal(userId, null, "u", Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new AuthenticatedPrincipal(userId, sessionId, "   ", Set.of()));
    }

    @Test
    void endpointRuleSupportsPublicAndRoleProtectedFactories() {
        EndpointRule anyMethodPublic = EndpointRule.permitAll(" /api/v1/auth/** ");
        assertNull(anyMethodPublic.method());
        assertEquals("/api/v1/auth/**", anyMethodPublic.pattern());
        assertTrue(anyMethodPublic.isPublic());

        EndpointRule postPublic = EndpointRule.permitAll(HttpMethod.POST, "/api/v1/auth/login");
        assertEquals(HttpMethod.POST, postPublic.method());
        assertTrue(postPublic.isPublic());

        EndpointRule adminOnly = EndpointRule.requireAnyRole(HttpMethod.PATCH, "/api/v1/admin/**", "ROLE_ADMIN", "moderator");
        assertFalse(adminOnly.isPublic());
        assertEquals(Set.of("ADMIN", "MODERATOR"), adminOnly.requiredRoles());

        assertThrows(IllegalArgumentException.class, () -> EndpointRule.permitAll("  "));
        assertThrows(IllegalArgumentException.class, () -> EndpointRule.requireAnyRole("/api/v1/admin/**"));
    }

    @Test
    void providersExposeCleanDefaultMethods() {
        ISecurityRouteProvider emptyProvider = new ISecurityRouteProvider() {
        };
        assertTrue(emptyProvider.publicEndpoints().isEmpty());
        assertTrue(emptyProvider.roleProtectedEndpoints().isEmpty());

        String userId = UUID.randomUUID().toString();
        AuthenticatedPrincipal principal = new AuthenticatedPrincipal(userId, UUID.randomUUID().toString(), "huy", Set.of("USER"));
        ICurrentUserProvider currentUserProvider = new ICurrentUserProvider() {
            @Override
            public AuthenticatedPrincipal requireCurrentUser() {
                return principal;
            }

            @Override
            public Optional<AuthenticatedPrincipal> findCurrentUser() {
                return Optional.of(principal);
            }
        };
        assertEquals(userId, currentUserProvider.requireCurrentUserId());
    }
}
