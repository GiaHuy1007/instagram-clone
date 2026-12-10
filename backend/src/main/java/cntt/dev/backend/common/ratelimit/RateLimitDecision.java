package cntt.dev.backend.common.ratelimit;

public record RateLimitDecision(
        boolean allowed,
        long retryAfterSeconds
) {
    public RateLimitDecision {
        retryAfterSeconds = allowed ? 0L : Math.max(1L, retryAfterSeconds);
    }

    public static RateLimitDecision allow() {
        return new RateLimitDecision(true, 0L);
    }

    public static RateLimitDecision deny(long retryAfterSeconds) {
        return new RateLimitDecision(false, retryAfterSeconds);
    }
}
