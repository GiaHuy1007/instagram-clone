package cntt.dev.backend.security.revocation;

import cntt.dev.backend.security.token.AccessTokenClaims;

import java.time.Duration;
import java.time.Instant;

public interface IAccessTokenRevocationStore {
    void revokeToken(String jti, Instant expiresAt);
    void revokeSession(String sessionId, Duration ttl);
    void revokeAllUserTokensIssuedBefore(String userId, Instant timestamp, Duration ttl);
    boolean isRevoked(AccessTokenClaims claims);
}
