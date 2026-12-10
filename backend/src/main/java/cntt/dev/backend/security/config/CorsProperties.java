package cntt.dev.backend.security.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

@ConfigurationProperties(prefix = "app.cors")
public record CorsProperties(
        List<String> allowedOrigins,
        List<String> allowedMethods,
        List<String> allowedHeaders,
        List<String> exposedHeaders,
        boolean allowCredentials,
        Duration maxAge
) {
    private static final List<String> DEFAULT_METHODS = List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");
    private static final Duration DEFAULT_MAX_AGE = Duration.ofHours(1);

    public CorsProperties {
        allowedOrigins = sanitizeList(allowedOrigins, List.of());
        allowedMethods = sanitizeList(allowedMethods, DEFAULT_METHODS);
        allowedHeaders = sanitizeList(allowedHeaders, List.of());
        exposedHeaders = sanitizeList(exposedHeaders, List.of());
        maxAge = (maxAge == null || maxAge.isNegative()) ? DEFAULT_MAX_AGE : maxAge;
    }

    private static List<String> sanitizeList(List<String> values, List<String> fallback) {
        if (values == null || values.isEmpty()) {
            return fallback;
        }
        List<String> cleaned = values.stream()
                .filter(v -> v != null && !v.isBlank())
                .map(String::trim)
                .toList();
        return cleaned.isEmpty() ? fallback : cleaned;
    }
}
