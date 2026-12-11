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
    private static final int TOKEN_BYTE_LENGTH = 32;
    private static final Base64.Encoder BASE64_URL_ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final JwtProperties jwtProperties;
    private final IClockProvider clockProvider;
    private final SecureRandom secureRandom;

    public SecureRandomRefreshTokenGenerator(JwtProperties jwtProperties, IClockProvider clockProvider, SecureRandom secureRandom) {
        this.jwtProperties = Objects.requireNonNull(jwtProperties, "jwtProperties must not be null");
        this.clockProvider = Objects.requireNonNull(clockProvider, "clockProvider must not be null");
        this.secureRandom = new SecureRandom();
    }

    @Override
    public IssuedRefreshToken generate() {
        Instant now = Objects.requireNonNull(this.clockProvider.now(), "clockProvider must not be null");
        byte[] bytes = new byte[TOKEN_BYTE_LENGTH];
        secureRandom.nextBytes(bytes);
        String token = BASE64_URL_ENCODER.encodeToString(bytes);
        return new IssuedRefreshToken(token, now.plus(jwtProperties.refreshTokenExpiration()));
    }
}
