package cntt.dev.backend.security.token;

import java.time.Instant;

public record IssuedAccessToken(String token, Instant expiresAt) {}