package cntt.dev.backend.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationTraceFilter extends OncePerRequestFilter {
    public static final String TRACE_ID_HEADER = "X-Trace-Id";
    public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
    public static final String TRACE_ID_MDC_KEY = "traceId";
    public static final String TRACE_ID_ATTRIBUTE = CorrelationTraceFilter.class.getName() + ".TRACE_ID";

    private static final Pattern SAFE_TRACE_ID = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String traceId = resolveOrGenerateTraceId(request);
        String previousTraceId = MDC.get(TRACE_ID_MDC_KEY);

        MDC.put(TRACE_ID_MDC_KEY, traceId);
        request.setAttribute(TRACE_ID_ATTRIBUTE, traceId);
        response.setHeader(TRACE_ID_HEADER, traceId);

        try {
            filterChain.doFilter(request, response);
        } finally {
            if (previousTraceId == null) {
                MDC.remove(TRACE_ID_MDC_KEY);
            } else {
                MDC.put(TRACE_ID_MDC_KEY, previousTraceId);
            }
        }
    }

    public static String currentTraceIdOrNull() {
        String traceId = MDC.get(TRACE_ID_MDC_KEY);
        return (traceId == null || traceId.isBlank()) ? null : traceId;
    }

    private static String resolveOrGenerateTraceId(HttpServletRequest request) {
        String candidate = request.getHeader(TRACE_ID_HEADER);
        if (!isValidTraceId(candidate)) {
            candidate = request.getHeader(CORRELATION_ID_HEADER);
        }
        return isValidTraceId(candidate) ? candidate.trim() : UUID.randomUUID().toString();
    }

    private static boolean isValidTraceId(String value) {
        return value != null && SAFE_TRACE_ID.matcher(value.trim()).matches();
    }
}
