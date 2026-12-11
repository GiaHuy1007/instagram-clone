package cntt.dev.backend.security.token;

import cntt.dev.backend.security.config.JwtProperties;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.util.*;

@Component
public class ConfigJwtKeyRingProvider implements IJwtKeyRingProvider {
    private static final int MIN_HMAC_KEY_BYTES = 32;

    private final String activeKeyId;
    private final SecretKey activeSigningKey;
    private final Map<String, SecretKey> verificationKeys;

    public ConfigJwtKeyRingProvider(JwtProperties jwtProperties) {
        Objects.requireNonNull(jwtProperties, "JwtProperties cannot be null");
        Map<String, String> configurationKeys = jwtProperties.keys();
        Map<String, SecretKey> decodeSecretKey = new HashMap<>(configurationKeys.size());
        for (Map.Entry<String, String> entry : configurationKeys.entrySet()) {
            String keyId = entry.getKey();
            decodeSecretKey.put(keyId, decodeSecretKey(keyId, entry.getValue()));
        }
        this.verificationKeys = Collections.unmodifiableMap(decodeSecretKey);
        this.activeKeyId = jwtProperties.activeKeyId();
        this.activeSigningKey = Objects.requireNonNull(this.verificationKeys.get(this.activeKeyId), "activeSigningKey cannot be null");
    }

    @Override
    public String activeKeyId() {
        return this.activeKeyId;
    }

    @Override
    public SecretKey activeSigningKey() {
        return this.activeSigningKey;
    }

    @Override
    public Optional<SecretKey> findVerificationKey(String keyId) {
        if (keyId == null || keyId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(this.verificationKeys.get(keyId));
    }

    private static SecretKey decodeSecretKey(String keyId, String base64Secret) {
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(base64Secret);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(e);
        }

        if (keyBytes.length < MIN_HMAC_KEY_BYTES) {
            throw new IllegalStateException("JWT key" + keyId + "must have at least " + MIN_HMAC_KEY_BYTES + " bytes");
        }
        return Keys.hmacShaKeyFor(keyBytes);
    }
}
