package cntt.dev.backend.common.ratelimit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimited {
    String bucket();

    int maxRequests();

    long windowSeconds();

    RateLimitKeyStrategy keyStrategy() default RateLimitKeyStrategy.IP;

    String targetExpression() default "";
}
