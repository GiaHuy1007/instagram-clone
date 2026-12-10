package cntt.dev.backend.security.token;

import java.time.Instant;

public record IssuedRefreshToken(String token, Instant expiresAt) {
}
