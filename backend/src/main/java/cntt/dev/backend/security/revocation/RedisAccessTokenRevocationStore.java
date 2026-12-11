package cntt.dev.backend.security.revocation;

import cntt.dev.backend.common.clock.IClockProvider;
import cntt.dev.backend.security.token.AccessTokenClaims;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

@Component
@ConditionalOnBean(StringRedisTemplate.class)
public class RedisAccessTokenRevocationStore implements IAccessTokenRevocationStore {
    private static final Logger log = LoggerFactory.getLogger(RedisAccessTokenRevocationStore.class);
    private static final String PREFIX_JTI = "sec:revoked:jti:";
    private static final String PREFIX_SESSION = "sec:revoked:session:";
    private static final String PREFIX_USER_BEFORE = "sec:revoked:user-before:";
    private static final String REVOKED_VALUE = "1";

    private static final RedisScript<Long> USER_REVOKED_BEFORE_LUA = RedisScript.of(
            new ClassPathResource("redis/revoke-user-tokens-before.lua"),
            Long.class
    );

    private final StringRedisTemplate redisTemplate;
    private final IClockProvider clockProvider;

    public RedisAccessTokenRevocationStore(StringRedisTemplate redisTemplate, IClockProvider clockProvider) {
        this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.clockProvider = Objects.requireNonNull(clockProvider, "clockProvider must not be null");
    }

    @Override
    public void revokeToken(String jti, Instant expiresAt) {
        String key = buildKey(PREFIX_JTI, jti, "jti");
        Objects.requireNonNull(expiresAt, "expiresAt must not be null");

        Instant now = Objects.requireNonNull(clockProvider.now(), "clockProvider.now() must not be null");
        Duration ttl = Duration.between(now, expiresAt);
        if (ttl.toMillis() <= 0) {
            return; // token đã hết hạn, không cần ghi vào Redis
        }

        redisTemplate.opsForValue().set(key, REVOKED_VALUE, ttl);
    }

    @Override
    public void revokeSession(String sessionId, Duration ttl) {
        String key = buildKey(PREFIX_SESSION, sessionId, "sessionId");
        redisTemplate.opsForValue().set(key, REVOKED_VALUE, ttl);
    }

    @Override
    public void revokeAllUserTokensIssuedBefore(String userId, Instant timestamp, Duration ttl) {
        String key = buildKey(PREFIX_USER_BEFORE, userId, "userId");
        Objects.requireNonNull(timestamp, "timestamp must not be null");
        long ttlMs = requirePositiveTtlMillis(ttl);

        redisTemplate.execute(
                USER_REVOKED_BEFORE_LUA,
                List.of(key),
                String.valueOf(timestamp.toEpochMilli()),
                String.valueOf(ttlMs)
        );
    }

    @Override
    public boolean isRevoked(AccessTokenClaims claims) {
        Objects.requireNonNull(claims, "claims must not be null");
        String jtiKey = buildKey(PREFIX_JTI, claims.jti(), "jti");
        String sessionKey = buildKey(PREFIX_SESSION, claims.sessionId(), "sessionId");
        String userBeforeKey = buildKey(PREFIX_USER_BEFORE, claims.userId(), "userId");
        Instant issuedAt = Objects.requireNonNull(claims.issuedAt(), "issuedAt must not be null");

        List<String> values = redisTemplate.opsForValue().multiGet(List.of(jtiKey, sessionKey, userBeforeKey));
        if (values == null || values.size() < 3) {
            throw new IllegalStateException("Unexpected Redis MGET response while checking token revocation");
        }

        if (values.get(0) != null || values.get(1) != null) {
            return true;
        }

        String revokedBeforeRaw = values.get(2);
        if (revokedBeforeRaw == null) {
            return false;
        }

        try {
            long revokedBeforeEpochMillis = Long.parseLong(revokedBeforeRaw.trim());
            return issuedAt.toEpochMilli() < revokedBeforeEpochMillis;
        } catch (NumberFormatException ex) {
            log.warn("Invalid user-before revocation timestamp in Redis for key '{}'; failing closed", userBeforeKey, ex);
            return true;
        }
    }

    private static String buildKey(String prefix, String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank");
        }
        return prefix + value.trim();
    }

    private static long requirePositiveTtlMillis(Duration ttl) {
        Objects.requireNonNull(ttl, "ttl must not be null");
        long ttlMs = ttl.toMillis();
        if (ttlMs <= 0) {
            throw new IllegalArgumentException("ttl must be positive");
        }
        return ttlMs;
    }
}