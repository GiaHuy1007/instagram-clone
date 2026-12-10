package cntt.dev.backend.common.ratelimit;

import cntt.dev.backend.common.clock.IClockProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Component
@ConditionalOnBean(StringRedisTemplate.class)
public class RedisSlidingWindowRateLimiter implements IRateLimiter {

    // Atomic sliding window via Redis ZSET prevents fixed-window boundary bursts and crash-induced permanent locks
    private static final String SLIDING_WINDOW_LUA = """
            local key = KEYS[1]
            local nowMs = tonumber(ARGV[1])
            local windowMs = tonumber(ARGV[2])
            local maxRequests = tonumber(ARGV[3])
            local member = ARGV[4]

            redis.call('ZREMRANGEBYSCORE', key, '-inf', nowMs - windowMs)
            local count = redis.call('ZCARD', key)
            if count >= maxRequests then
                local oldest = redis.call('ZRANGE', key, 0, 0, 'WITHSCORES')
                local retryAfterSeconds = math.max(1, math.ceil(windowMs / 1000))
                if oldest and oldest[2] then
                    local oldestScore = tonumber(oldest[2])
                    local remainingMs = (oldestScore + windowMs) - nowMs
                    retryAfterSeconds = math.max(1, math.ceil(remainingMs / 1000))
                end
                return {0, retryAfterSeconds}
            end

            redis.call('ZADD', key, nowMs, member)
            redis.call('PEXPIRE', key, windowMs)
            return {1, 0}
            """;

    @SuppressWarnings("rawtypes")
    private static final DefaultRedisScript<List> SCRIPT = createScript();

    private final StringRedisTemplate redisTemplate;
    private final IClockProvider clockProvider;

    public RedisSlidingWindowRateLimiter(StringRedisTemplate redisTemplate, IClockProvider clockProvider) {
        this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.clockProvider = Objects.requireNonNull(clockProvider, "clockProvider must not be null");
    }

    @Override
    public RateLimitDecision tryAcquire(String key, int maxRequests, Duration window) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key must not be null or blank");
        }
        if (maxRequests < 1) {
            throw new IllegalArgumentException("maxRequests must be at least 1");
        }
        if (window == null || window.toMillis() <= 0) {
            throw new IllegalArgumentException("window must be positive");
        }

        long nowMs = clockProvider.now().toEpochMilli();
        long windowMs = window.toMillis();
        String requestId = UUID.randomUUID().toString();

        List<?> result = redisTemplate.execute(
                SCRIPT,
                List.of(key.trim()),
                String.valueOf(nowMs),
                String.valueOf(windowMs),
                String.valueOf(maxRequests),
                requestId
        );

        if (result == null || result.size() < 2 || !(result.get(0) instanceof Number allowedNum)
                || !(result.get(1) instanceof Number retryAfterNum)) {
            throw new IllegalStateException("Unexpected response from Redis sliding window rate limiter script");
        }

        return allowedNum.longValue() == 1L
                ? RateLimitDecision.allow()
                : RateLimitDecision.deny(retryAfterNum.longValue());
    }

    @SuppressWarnings("rawtypes")
    private static DefaultRedisScript<List> createScript() {
        DefaultRedisScript<List> script = new DefaultRedisScript<>();
        script.setScriptText(SLIDING_WINDOW_LUA);
        script.setResultType(List.class);
        return script;
    }
}
