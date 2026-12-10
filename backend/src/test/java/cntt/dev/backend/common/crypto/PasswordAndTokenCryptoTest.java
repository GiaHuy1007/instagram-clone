package cntt.dev.backend.common.crypto;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordAndTokenCryptoTest {

    @Test
    void delegatingPasswordCryptoAdapterHashesVerifiesAndDetectsUpgrades() {
        // Use lower strength in test for fast execution while exercising the exact CryptoConfig wiring
        PasswordEncoder encoder = CryptoConfig.createDelegatingPasswordEncoder(10);
        DelegatingPasswordCryptoAdapter adapter = new DelegatingPasswordCryptoAdapter(encoder);

        String hash = adapter.hash("Str0ng!Pass");
        assertTrue(hash.startsWith("{bcrypt}$2a$10$"));
        assertTrue(adapter.verify("Str0ng!Pass", hash));
        assertFalse(adapter.verify("WrongPass", hash));
        assertFalse(adapter.needsUpgrade(hash));

        String weakerCostHash = "{bcrypt}" + new BCryptPasswordEncoder(4).encode("Str0ng!Pass");
        assertTrue(adapter.verify("Str0ng!Pass", weakerCostHash));
        assertTrue(adapter.needsUpgrade(weakerCostHash));

        String legacyUnprefixedHash = new BCryptPasswordEncoder(4).encode("Str0ng!Pass");
        assertTrue(adapter.verify("Str0ng!Pass", legacyUnprefixedHash));
        assertTrue(adapter.needsUpgrade(legacyUnprefixedHash));

        assertTrue(adapter.needsUpgrade("{sha256}legacyhash"));
        assertFalse(adapter.needsUpgrade(null));
        assertFalse(adapter.needsUpgrade("   "));
    }

    @Test
    void delegatingPasswordCryptoAdapterValidatesBoundsAndHandlesInvalidInputsSafely() {
        DelegatingPasswordCryptoAdapter adapter = new DelegatingPasswordCryptoAdapter(
                CryptoConfig.createDelegatingPasswordEncoder(4)
        );

        assertThrows(IllegalArgumentException.class, () -> adapter.hash(null));
        assertThrows(IllegalArgumentException.class, () -> adapter.hash("   "));
        assertThrows(IllegalArgumentException.class, () -> adapter.hash("a".repeat(73)));
        // 25 four-byte emoji chars = 100 UTF-8 bytes > 72 bytes
        assertThrows(IllegalArgumentException.class, () -> adapter.hash("🔐".repeat(25)));

        assertFalse(adapter.verify(null, "{bcrypt}$2a$04$abc"));
        assertFalse(adapter.verify("   ", "{bcrypt}$2a$04$abc"));
        assertFalse(adapter.verify("pass", null));
        assertFalse(adapter.verify("pass", "   "));
        assertFalse(adapter.verify("a".repeat(73), "{bcrypt}$2a$04$abc"));
        assertFalse(adapter.verify("pass", "{unknown}hash"));
    }

    @Test
    void cryptoConfigCreatesBeanUsingStrength12() {
        CryptoConfig config = new CryptoConfig();
        DelegatingPasswordCryptoAdapter adapter = config.delegatingPasswordCryptoAdapter();
        String weakerHash = "{bcrypt}" + new BCryptPasswordEncoder(10).encode("Pass123!");
        assertTrue(adapter.needsUpgrade(weakerHash));
    }

    @Test
    void sha256TokenDigesterMatchesStandardVectorAndRejectsBlankInput() {
        Sha256TokenDigester digester = new Sha256TokenDigester();

        assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                digester.sha256Hex("abc")
        );
        assertEquals(64, digester.sha256Hex("refresh-token-value").length());

        assertThrows(IllegalArgumentException.class, () -> digester.sha256Hex(null));
        assertThrows(IllegalArgumentException.class, () -> digester.sha256Hex("   "));
    }
}
