package cntt.dev.backend.security.token;

import java.time.Instant;
import java.util.Set;

public record AccessTokenClaims(
        String jti,
        String userId,
        String sessionId,
        String username,
        Set<String> roles,
        Instant issuedAt,
        Instant expiresAt
) {
}
