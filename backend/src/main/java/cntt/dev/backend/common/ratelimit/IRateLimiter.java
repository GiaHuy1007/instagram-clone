package cntt.dev.backend.common.ratelimit;

import java.time.Duration;

public interface IRateLimiter {
    RateLimitDecision tryAcquire(String key, int maxRequests, Duration window);
}
