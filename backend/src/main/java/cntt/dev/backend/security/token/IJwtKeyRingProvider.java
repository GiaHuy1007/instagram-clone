package cntt.dev.backend.security.token;

import javax.crypto.SecretKey;
import java.util.Optional;

public interface IJwtKeyRingProvider {
    String activeKeyId();
    SecretKey activeSigningKey();
    Optional<SecretKey> findVerificationKey(String keyId);
}
