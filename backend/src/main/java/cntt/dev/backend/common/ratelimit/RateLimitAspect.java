package cntt.dev.backend.common.ratelimit;

import cntt.dev.backend.common.exception.CommonErrorCode;
import cntt.dev.backend.common.exception.CommonException;
import cntt.dev.backend.common.exception.GlobalExceptionHandler;
import cntt.dev.backend.common.security.AuthenticatedPrincipal;
import cntt.dev.backend.common.security.ICurrentUserProvider;
import cntt.dev.backend.common.web.ClientContext;
import cntt.dev.backend.common.web.IClientContextResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.expression.EvaluationException;
import org.springframework.expression.Expression;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.ParseException;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.SimpleEvaluationContext;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Aspect
@Component
@ConditionalOnBean(IRateLimiter.class)
public class RateLimitAspect {
    private static final String KEY_PREFIX = "ratelimit:";

    private final IRateLimiter rateLimiter;
    private final IClientContextResolver clientContextResolver;
    private final ObjectProvider<ICurrentUserProvider> currentUserProvider;
    private final ExpressionParser expressionParser = new SpelExpressionParser();
    private final ConcurrentHashMap<String, Expression> expressionCache = new ConcurrentHashMap<>();

    public RateLimitAspect(
            IRateLimiter rateLimiter,
            IClientContextResolver clientContextResolver,
            ObjectProvider<ICurrentUserProvider> currentUserProvider
    ) {
        this.rateLimiter = Objects.requireNonNull(rateLimiter, "rateLimiter must not be null");
        this.clientContextResolver = Objects.requireNonNull(
                clientContextResolver,
                "clientContextResolver must not be null"
        );
        this.currentUserProvider = Objects.requireNonNull(currentUserProvider, "currentUserProvider must not be null");
    }

    @Around("@annotation(rateLimited)")
    public Object enforceRateLimit(ProceedingJoinPoint joinPoint, RateLimited rateLimited) throws Throwable {
        String bucket = sanitizeKeySegment(rateLimited.bucket(), "default");
        String subjectKey = resolveSubjectKey(joinPoint, rateLimited);
        String redisKey = KEY_PREFIX + bucket + ":" + subjectKey;

        RateLimitDecision decision = rateLimiter.tryAcquire(
                redisKey,
                rateLimited.maxRequests(),
                Duration.ofSeconds(rateLimited.windowSeconds())
        );

        if (!decision.allowed()) {
            throw new CommonException(
                    CommonErrorCode.RATE_LIMITED,
                    CommonErrorCode.RATE_LIMITED.getDefaultMessage(),
                    Map.of(GlobalExceptionHandler.RETRY_AFTER_METADATA_KEY, decision.retryAfterSeconds())
            );
        }

        return joinPoint.proceed();
    }

    private String resolveSubjectKey(ProceedingJoinPoint joinPoint, RateLimited rateLimited) {
        return switch (rateLimited.keyStrategy()) {
            case IP -> resolveClientIp();
            case USER_ID -> resolveCurrentUserId().orElseGet(() -> "ip_" + resolveClientIp());
            case IP_AND_TARGET -> resolveClientIp() + ":" + resolveTarget(joinPoint, rateLimited.targetExpression());
        };
    }

    private Optional<String> resolveCurrentUserId() {
        ICurrentUserProvider provider = currentUserProvider.getIfAvailable();
        if (provider == null) {
            return Optional.empty();
        }
        return provider.findCurrentUser()
                .map(AuthenticatedPrincipal::userId)
                .filter(id -> id != null && !id.isBlank())
                .map(id -> sanitizeKeySegment(id, ClientContext.UNKNOWN));
    }

    private String resolveClientIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes servletAttributes) {
            HttpServletRequest request = servletAttributes.getRequest();
            return sanitizeKeySegment(clientContextResolver.resolve(request).ipAddress(), ClientContext.UNKNOWN);
        }
        return ClientContext.UNKNOWN;
    }

    private String resolveTarget(ProceedingJoinPoint joinPoint, String targetExpression) {
        String fallback = joinPoint.getSignature() != null ? joinPoint.getSignature().getName() : "target";
        if (targetExpression == null || targetExpression.isBlank()) {
            return sanitizeKeySegment(fallback, "target");
        }

        if (!(joinPoint.getSignature() instanceof MethodSignature methodSignature)) {
            return sanitizeKeySegment(fallback, "target");
        }

        String[] parameterNames = methodSignature.getParameterNames();
        Object[] args = joinPoint.getArgs();
        SimpleEvaluationContext context = SimpleEvaluationContext.forReadOnlyDataBinding().build();
        if (parameterNames != null && args != null) {
            int count = Math.min(parameterNames.length, args.length);
            for (int i = 0; i < count; i++) {
                if (parameterNames[i] != null) {
                    context.setVariable(parameterNames[i], args[i]);
                }
            }
        }

        try {
            Expression expression = expressionCache.computeIfAbsent(
                    targetExpression.trim(),
                    expressionParser::parseExpression
            );
            Object evaluated = expression.getValue(context);
            return evaluated == null
                    ? sanitizeKeySegment(fallback, "target")
                    : sanitizeKeySegment(String.valueOf(evaluated).toLowerCase(Locale.ROOT), fallback);
        } catch (ParseException | EvaluationException ex) {
            return sanitizeKeySegment(fallback, "target");
        }
    }

    private static String sanitizeKeySegment(String raw, String fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String cleaned = raw.trim().replaceAll("[\\s\\p{Cntrl}]+", "_");
        return cleaned.isEmpty() ? fallback : cleaned;
    }
}
