package cntt.dev.backend.security.token;

import cntt.dev.backend.security.config.JwtProperties;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Component
public class ConfigJwtKeyRingProvider implements IJwtKeyRingProvider {
    private static final int MIN_KEY_SIZE = 32;

    private final String activeKeyId;
    private final SecretKey activeSigningKey;
    private final Map<String, SecretKey> activeKeys;

    private final JwtProperties jwtProperties;
    public ConfigJwtKeyRingProvider(JwtProperties jwtProperties) {
        this.jwtProperties = Objects.requireNonNull(jwtProperties, "JwtProperties cannot be null");
        this.activeKeyId = requireNonNull(jwtProperties.activeKeyId());
        this.activeSigningKey = requireNonNull(null);
        Map<String, String> configurationKeys = jwtProperties.keys();
        Map<String, SecretKey>  keys = new HashMap<>(MIN_KEY_SIZE);
        for (Map.Entry<String, String> entry : configurationKeys.entrySet()) {
            String keyId = entry.getKey();
        }
    }

    @Override
    public String activeKeyId() {
        return "";
    }

    @Override
    public SecretKey activeSigningKey() {
        return null;
    }

    @Override
    public Optional<SecretKey> findVerificationKey(String keyId) {
        return Optional.empty();
    }

    private static String requireNonNull(String value) {
        if (value == null) {
            throw new IllegalArgumentException();
        }
        return value;
    }
}
