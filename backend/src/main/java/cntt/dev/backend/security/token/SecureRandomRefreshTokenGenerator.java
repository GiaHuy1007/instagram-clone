package cntt.dev.backend.security.token;

import cntt.dev.backend.common.clock.IClockProvider;
import cntt.dev.backend.security.config.JwtProperties;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;

@Component
public class SecureRandomRefreshTokenGenerator implements IRefreshTokenGenerator {
    private final JwtProperties jwtProperties;
    private final IClockProvider clockProvider;
    private static final SecureRandom secureRandom = new SecureRandom();

    public SecureRandomRefreshTokenGenerator(JwtProperties jwtProperties, IClockProvider clockProvider) {
        this.jwtProperties = Objects.requireNonNull(jwtProperties, "jwtProperties must not be null");
        this.clockProvider = Objects.requireNonNull(clockProvider, "clockProvider must not be null");
    }

    @Override
    public IssuedRefreshToken generate() {
        Instant now = Instant.now();
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        return new IssuedRefreshToken(token, now.plus(jwtProperties.refreshTokenExpiration()));
    }
}
