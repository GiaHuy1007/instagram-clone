package cntt.dev.backend.common.crypto;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AesGcmSecretCipherTest {

    private static final String VALID_BASE64_KEY = "aW5zdGFncmFtLWRldi1hZXMyNTYtc2VjcmV0LWtleSE=";
    private static final String OTHER_BASE64_KEY = Base64.getEncoder()
            .encodeToString("another-dev-aes256-secret-key-99".getBytes(StandardCharsets.UTF_8));

    @Test
    void encryptAndDecryptRoundTripWithUnicodeAndEmptyString() {
        AesGcmSecretCipher cipher = new AesGcmSecretCipher(VALID_BASE64_KEY);

        String totpSecret = "JBSWY3DPEHPK3PXP";
        String encrypted = cipher.encrypt(totpSecret);
        assertTrue(encrypted.startsWith("v1:"));
        assertNotEquals(totpSecret, encrypted);
        assertEquals(totpSecret, cipher.decrypt(encrypted));

        String unicode = "bí-mật-2FA-🔐";
        assertEquals(unicode, cipher.decrypt(cipher.encrypt(unicode)));

        String empty = "";
        assertEquals(empty, cipher.decrypt(cipher.encrypt(empty)));
    }

    @Test
    void encryptUsesUniqueRandomIvPerInvocation() {
        AesGcmSecretCipher cipher = new AesGcmSecretCipher(VALID_BASE64_KEY);

        String first = cipher.encrypt("SAME_SECRET");
        String second = cipher.encrypt("SAME_SECRET");

        assertNotEquals(first, second);
        assertEquals("SAME_SECRET", cipher.decrypt(first));
        assertEquals("SAME_SECRET", cipher.decrypt(second));
    }

    @Test
    void decryptRejectsTamperedCiphertextOrWrongKey() {
        AesGcmSecretCipher cipher = new AesGcmSecretCipher(VALID_BASE64_KEY);
        AesGcmSecretCipher otherCipher = new AesGcmSecretCipher(OTHER_BASE64_KEY);

        String encrypted = cipher.encrypt("TOP_SECRET_VALUE");
        byte[] raw = Base64.getDecoder().decode(encrypted.substring("v1:".length()));
        raw[raw.length - 1] ^= 0x01;
        String tampered = "v1:" + Base64.getEncoder().encodeToString(raw);

        assertThrows(IllegalArgumentException.class, () -> cipher.decrypt(tampered));
        assertThrows(IllegalArgumentException.class, () -> otherCipher.decrypt(encrypted));
    }

    @Test
    void rejectsInvalidKeyLengthsAndMalformedInputs() {
        byte[] shortKey = new byte[16];
        assertThrows(IllegalArgumentException.class, () -> new AesGcmSecretCipher(shortKey));
        assertThrows(IllegalArgumentException.class, () -> new AesGcmSecretCipher("   "));
        assertThrows(IllegalArgumentException.class, () -> new AesGcmSecretCipher("not-valid-base64!!!"));

        AesGcmSecretCipher cipher = new AesGcmSecretCipher(VALID_BASE64_KEY);
        assertThrows(IllegalArgumentException.class, () -> cipher.encrypt(null));
        assertThrows(IllegalArgumentException.class, () -> cipher.decrypt(null));
        assertThrows(IllegalArgumentException.class, () -> cipher.decrypt("v2:AAAA"));
        assertThrows(IllegalArgumentException.class, () -> cipher.decrypt("v1:not-base64!!!"));
        assertThrows(IllegalArgumentException.class, () -> cipher.decrypt("v1:" + Base64.getEncoder().encodeToString(new byte[10])));
    }
}
