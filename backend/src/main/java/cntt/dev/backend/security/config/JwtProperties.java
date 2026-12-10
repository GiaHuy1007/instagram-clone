package cntt.dev.backend.security.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

@ConfigurationProperties(prefix = "app.jwt")
public record JwtProperties(
        String issuer,
        Duration accessTokenExpiration,
        Duration refreshTokenExpiration,
        String activeKeyId,
        Map<String, String> keys
) {
    public JwtProperties {
        issuer = requireNotBlank(issuer, "app.jwt.issuer");
        accessTokenExpiration = requirePositive(accessTokenExpiration, "app.jwt.access-token-expiration");
        refreshTokenExpiration = requirePositive(refreshTokenExpiration, "app.jwt.refresh-token-expiration");
        activeKeyId = requireNotBlank(activeKeyId, "app.jwt.active-key-id");
        keys = sanitizeKeys(keys, activeKeyId);
    }

    // Avoid leaking signing secrets if JwtProperties is logged
    @Override
    public String toString() {
        return "JwtProperties[issuer=%s, accessTokenExpiration=%s, refreshTokenExpiration=%s, activeKeyId=%s, keyIds=%s]"
                .formatted(issuer, accessTokenExpiration, refreshTokenExpiration, activeKeyId, keys.keySet());
    }

    private static String requireNotBlank(String value, String propertyName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(propertyName + " must not be blank");
        }
        return value.trim();
    }

    private static Duration requirePositive(Duration value, String propertyName) {
        if (value == null || !value.isPositive()) {
            throw new IllegalArgumentException(propertyName + " must be positive");
        }
        return value;
    }

    private static Map<String, String> sanitizeKeys(Map<String, String> rawKeys, String activeKeyId) {
        if (rawKeys == null || rawKeys.isEmpty()) {
            throw new IllegalArgumentException("app.jwt.keys must not be empty");
        }
        Map<String, String> normalized = new LinkedHashMap<>(rawKeys.size());
        for (Map.Entry<String, String> entry : rawKeys.entrySet()) {
            String kid = requireNotBlank(entry.getKey(), "app.jwt.keys key id");
            String secret = requireNotBlank(entry.getValue(), "app.jwt.keys['" + kid + "']");
            if (normalized.put(kid, secret) != null) {
                throw new IllegalArgumentException("app.jwt.keys contains duplicate key id '" + kid + "'");
            }
        }
        if (!normalized.containsKey(activeKeyId)) {
            throw new IllegalArgumentException("app.jwt.keys must contain activeKeyId '" + activeKeyId + "'");
        }
        return Collections.unmodifiableMap(normalized);
    }
}
