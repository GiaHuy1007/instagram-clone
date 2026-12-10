package cntt.dev.backend.common.crypto;

import org.springframework.security.crypto.password.PasswordEncoder;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

public class DelegatingPasswordCryptoAdapter implements IPasswordHasher, IPasswordVerifier {
    private static final int MAX_BCRYPT_BYTES = 72;

    private final PasswordEncoder passwordEncoder;

    public DelegatingPasswordCryptoAdapter(PasswordEncoder passwordEncoder) {
        this.passwordEncoder = Objects.requireNonNull(passwordEncoder, "passwordEncoder must not be null");
    }

    @Override
    public String hash(String rawPassword) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new IllegalArgumentException("rawPassword must not be null or blank");
        }
        if (exceedsMaxBytes(rawPassword)) {
            throw new IllegalArgumentException("Raw password must not exceed 72 UTF-8 bytes");
        }

        return passwordEncoder.encode(rawPassword);
    }

    @Override
    public boolean verify(String rawPassword, String passwordHash) {
        if (rawPassword == null || rawPassword.isBlank()
                || passwordHash == null || passwordHash.isBlank()
                || exceedsMaxBytes(rawPassword)) {
            return false;
        }

        try {
            return passwordEncoder.matches(rawPassword, passwordHash);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    @Override
    public boolean needsUpgrade(String passwordHash) {
        if (passwordHash == null || passwordHash.isBlank()) {
            return false;
        }

        try {
            return passwordEncoder.upgradeEncoding(passwordHash);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private boolean exceedsMaxBytes(String rawPassword) {
        return rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_BYTES;
    }
}
