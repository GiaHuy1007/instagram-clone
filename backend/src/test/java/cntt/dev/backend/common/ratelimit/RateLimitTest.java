package cntt.dev.backend.common.ratelimit;

import cntt.dev.backend.common.clock.IClockProvider;
import cntt.dev.backend.common.exception.CommonErrorCode;
import cntt.dev.backend.common.exception.CommonException;
import cntt.dev.backend.common.exception.GlobalExceptionHandler;
import cntt.dev.backend.common.security.AuthenticatedPrincipal;
import cntt.dev.backend.common.security.ICurrentUserProvider;
import cntt.dev.backend.common.web.ClientContext;
import cntt.dev.backend.common.web.IClientContextResolver;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RateLimitTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-06T12:00:00Z");

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisSlidingWindowRateLimiterExecutesAtomicScriptAndParsesDecisions() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        IClockProvider clockProvider = () -> FIXED_NOW;
        RedisSlidingWindowRateLimiter limiter = new RedisSlidingWindowRateLimiter(redisTemplate, clockProvider);

        when(redisTemplate.execute(any(RedisScript.class), eq(List.of("ratelimit:login:10.0.0.1")), any(), any(), any(), any()))
                .thenReturn(List.of(1L, 0L))
                .thenReturn(List.of(0L, 23L));

        RateLimitDecision allowed = limiter.tryAcquire("ratelimit:login:10.0.0.1", 5, Duration.ofSeconds(60));
        assertTrue(allowed.allowed());
        assertEquals(0L, allowed.retryAfterSeconds());

        RateLimitDecision denied = limiter.tryAcquire("ratelimit:login:10.0.0.1", 5, Duration.ofSeconds(60));
        assertFalse(denied.allowed());
        assertEquals(23L, denied.retryAfterSeconds());

        assertThrows(IllegalArgumentException.class, () -> limiter.tryAcquire("   ", 5, Duration.ofSeconds(60)));
        assertThrows(IllegalArgumentException.class, () -> limiter.tryAcquire("k", 0, Duration.ofSeconds(60)));
        assertThrows(IllegalArgumentException.class, () -> limiter.tryAcquire("k", 5, Duration.ZERO));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rateLimitAspectBuildsKeysForAllStrategiesAndThrows429WhenDenied() throws Throwable {
        IRateLimiter rateLimiter = mock(IRateLimiter.class);
        IClientContextResolver clientContextResolver = mock(IClientContextResolver.class);
        ObjectProvider<ICurrentUserProvider> userProvider = mock(ObjectProvider.class);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("203.0.113.10");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(clientContextResolver.resolve(request)).thenReturn(new ClientContext("203.0.113.10", "Mozilla"));

        RateLimitAspect aspect = new RateLimitAspect(rateLimiter, clientContextResolver, userProvider);

        // 1. IP strategy - allowed
        ProceedingJoinPoint ipJoinPoint = mockJoinPoint("login", new String[]{"req"}, new Object[]{new LoginDto("Huy@Test.com")});
        RateLimited ipAnnotation = SampleEndpoint.class.getDeclaredMethod("byIp").getAnnotation(RateLimited.class);
        when(rateLimiter.tryAcquire("ratelimit:auth_login:203.0.113.10", 5, Duration.ofSeconds(60)))
                .thenReturn(RateLimitDecision.allow());
        when(ipJoinPoint.proceed()).thenReturn("ok");

        assertEquals("ok", aspect.enforceRateLimit(ipJoinPoint, ipAnnotation));
        verify(ipJoinPoint).proceed();

        // 2. USER_ID strategy - uses authenticated principal id
        String userId = UUID.randomUUID().toString();
        ICurrentUserProvider currentUser = mock(ICurrentUserProvider.class);
        when(currentUser.findCurrentUser()).thenReturn(Optional.of(
                new AuthenticatedPrincipal(userId, UUID.randomUUID().toString(), "huy", Set.of("USER"))
        ));
        when(userProvider.getIfAvailable()).thenReturn(currentUser);

        ProceedingJoinPoint userJoinPoint = mockJoinPoint("follow", new String[]{}, new Object[]{});
        RateLimited userAnnotation = SampleEndpoint.class.getDeclaredMethod("byUser").getAnnotation(RateLimited.class);
        when(rateLimiter.tryAcquire("ratelimit:social_follow:" + userId, 30, Duration.ofSeconds(60)))
                .thenReturn(RateLimitDecision.allow());
        when(userJoinPoint.proceed()).thenReturn("followed");

        assertEquals("followed", aspect.enforceRateLimit(userJoinPoint, userAnnotation));

        // 3. IP_AND_TARGET strategy - denied throws 429 CommonException with retryAfterSeconds metadata
        ProceedingJoinPoint targetJoinPoint = mockJoinPoint("sendOtp", new String[]{"req"}, new Object[]{new LoginDto("Huy@Test.com")});
        RateLimited targetAnnotation = SampleEndpoint.class.getDeclaredMethod("byIpAndTarget", LoginDto.class)
                .getAnnotation(RateLimited.class);
        when(rateLimiter.tryAcquire("ratelimit:signup_otp:203.0.113.10:huy@test.com", 3, Duration.ofSeconds(300)))
                .thenReturn(RateLimitDecision.deny(120L));

        CommonException ex = assertThrows(
                CommonException.class,
                () -> aspect.enforceRateLimit(targetJoinPoint, targetAnnotation)
        );
        assertEquals(CommonErrorCode.RATE_LIMITED, ex.getErrorCode());
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, ex.getHttpStatus());
        assertEquals(120L, ex.getMetadata().get(GlobalExceptionHandler.RETRY_AFTER_METADATA_KEY));
        verify(targetJoinPoint, never()).proceed();
    }

    @Test
    @SuppressWarnings("unchecked")
    void rateLimitAspectBlocksUnsafeSpelExpressions() throws Throwable {
        IRateLimiter rateLimiter = mock(IRateLimiter.class);
        IClientContextResolver clientContextResolver = mock(IClientContextResolver.class);
        ObjectProvider<ICurrentUserProvider> userProvider = mock(ObjectProvider.class);
        when(rateLimiter.tryAcquire(any(), eq(5), eq(Duration.ofSeconds(60)))).thenReturn(RateLimitDecision.allow());

        RateLimitAspect aspect = new RateLimitAspect(rateLimiter, clientContextResolver, userProvider);
        ProceedingJoinPoint jp = mockJoinPoint("unsafeTarget", new String[]{}, new Object[]{});
        when(jp.proceed()).thenReturn("safe");

        RateLimited unsafeAnnotation = SampleEndpoint.class.getDeclaredMethod("unsafeTarget")
                .getAnnotation(RateLimited.class);

        assertEquals("safe", aspect.enforceRateLimit(jp, unsafeAnnotation));
        verify(rateLimiter).tryAcquire("ratelimit:test:unknown:unsafeTarget", 5, Duration.ofSeconds(60));
    }

    private static ProceedingJoinPoint mockJoinPoint(String methodName, String[] paramNames, Object[] args) {
        ProceedingJoinPoint jp = mock(ProceedingJoinPoint.class);
        MethodSignature sig = mock(MethodSignature.class);
        when(sig.getName()).thenReturn(methodName);
        when(sig.getParameterNames()).thenReturn(paramNames);
        when(jp.getSignature()).thenReturn(sig);
        when(jp.getArgs()).thenReturn(args);
        return jp;
    }

    record LoginDto(String email) {
    }

    static class SampleEndpoint {
        @RateLimited(bucket = "auth_login", maxRequests = 5, windowSeconds = 60, keyStrategy = RateLimitKeyStrategy.IP)
        void byIp() {
        }

        @RateLimited(bucket = "social_follow", maxRequests = 30, windowSeconds = 60, keyStrategy = RateLimitKeyStrategy.USER_ID)
        void byUser() {
        }

        @RateLimited(
                bucket = "signup_otp",
                maxRequests = 3,
                windowSeconds = 300,
                keyStrategy = RateLimitKeyStrategy.IP_AND_TARGET,
                targetExpression = "#req.email"
        )
        void byIpAndTarget(LoginDto req) {
        }

        @RateLimited(
                bucket = "test",
                maxRequests = 5,
                windowSeconds = 60,
                keyStrategy = RateLimitKeyStrategy.IP_AND_TARGET,
                targetExpression = "T(java.lang.System).exit(1)"
        )
        void unsafeTarget() {
        }
    }
}
