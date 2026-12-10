package cntt.dev.backend.common.crypto;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

@Component
public class AesGcmSecretCipher implements ISecretCipher {
    private static final String ALGORITHM = "AES";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String VERSION_PREFIX = "v1:";
    private static final byte[] VERSION_AAD = "v1".getBytes(StandardCharsets.UTF_8);
    private static final int AES_256_KEY_BYTES = 32;
    private static final int IV_LENGTH_BYTES = 12;
    private static final int GCM_TAG_LENGTH_BITS = 128;
    private static final int GCM_TAG_LENGTH_BYTES = GCM_TAG_LENGTH_BITS / Byte.SIZE;

    private final SecretKey secretKey;
    private final SecureRandom secureRandom;

    @Autowired
    public AesGcmSecretCipher(@Value("${app.crypto.secret-key}") String base64Key) {
        this(decodeBase64Key(base64Key));
    }

    public AesGcmSecretCipher(byte[] keyBytes) {
        if (keyBytes == null || keyBytes.length != AES_256_KEY_BYTES) {
            throw new IllegalArgumentException("AES-256 secret key must be exactly 32 bytes");
        }
        this.secretKey = new SecretKeySpec(keyBytes, ALGORITHM);
        this.secureRandom = new SecureRandom();
    }

    @Override
    public String encrypt(String plaintext) {
        if (plaintext == null) {
            throw new IllegalArgumentException("plaintext must not be null");
        }

        byte[] iv = new byte[IV_LENGTH_BYTES];
        secureRandom.nextBytes(iv);

        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
            cipher.updateAAD(VERSION_AAD);

            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = ByteBuffer.allocate(iv.length + encrypted.length)
                    .put(iv)
                    .put(encrypted)
                    .array();

            return VERSION_PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to encrypt secret with AES-256-GCM", ex);
        }
    }

    @Override
    public String decrypt(String ciphertext) {
        if (ciphertext == null || !ciphertext.startsWith(VERSION_PREFIX)) {
            throw new IllegalArgumentException("Invalid ciphertext format");
        }

        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(ciphertext.substring(VERSION_PREFIX.length()));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid Base64 ciphertext", ex);
        }

        if (decoded.length < IV_LENGTH_BYTES + GCM_TAG_LENGTH_BYTES) {
            throw new IllegalArgumentException("Ciphertext payload is truncated");
        }

        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, decoded, 0, IV_LENGTH_BYTES));
            cipher.updateAAD(VERSION_AAD);

            byte[] plaintextBytes = cipher.doFinal(decoded, IV_LENGTH_BYTES, decoded.length - IV_LENGTH_BYTES);
            return new String(plaintextBytes, StandardCharsets.UTF_8);
        } catch (AEADBadTagException ex) {
            throw new IllegalArgumentException("Ciphertext authentication failed: invalid key or tampered payload", ex);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to decrypt secret with AES-256-GCM", ex);
        }
    }

    private static byte[] decodeBase64Key(String base64Key) {
        if (base64Key == null || base64Key.isBlank()) {
            throw new IllegalArgumentException("app.crypto.secret-key must not be null or blank");
        }
        try {
            return Base64.getDecoder().decode(base64Key.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("app.crypto.secret-key must be valid Base64", ex);
        }
    }
}
