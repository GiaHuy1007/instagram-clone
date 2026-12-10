package cntt.dev.backend.security.token;

import cntt.dev.backend.common.clock.IClockProvider;
import cntt.dev.backend.common.security.AuthenticatedPrincipal;
import cntt.dev.backend.security.config.JwtProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigJwtKeyRingProviderTest {

    private static final String SECRET_V1_RAW = "config-keyring-secret-v1-at-least-32-bytes";
    private static final String SECRET_V2_RAW = "config-keyring-secret-v2-at-least-32-bytes";
    private static final String SECRET_V1_B64 = Base64.getEncoder()
            .encodeToString(SECRET_V1_RAW.getBytes(StandardCharsets.UTF_8));
    private static final String SECRET_V2_B64 = Base64.getEncoder()
            .encodeToString(SECRET_V2_RAW.getBytes(StandardCharsets.UTF_8));

    @Test
    void constructorRejectsNullProperties() {
        assertThrows(NullPointerException.class, () -> new ConfigJwtKeyRingProvider(null));
    }

    @Test
    void preDecodesMultipleKeysAndSupportsKeyLookup() {
        JwtProperties properties = new JwtProperties(
                "instagram-clone",
                Duration.ofMinutes(15),
                Duration.ofDays(7),
                "v2",
                Map.of("v1", SECRET_V1_B64, "v2", SECRET_V2_B64)
        );

        ConfigJwtKeyRingProvider provider = new ConfigJwtKeyRingProvider(properties);

        assertEquals("v2", provider.activeKeyId());
        SecretKey activeKey = provider.activeSigningKey();
        assertNotNull(activeKey);
        assertArrayEquals(SECRET_V2_RAW.getBytes(StandardCharsets.UTF_8), activeKey.getEncoded());

        SecretKey lookedUpV2 = provider.findVerificationKey("v2").orElseThrow();
        assertSame(activeKey, lookedUpV2);

        SecretKey lookedUpV1 = provider.findVerificationKey(" v1 ").orElseThrow();
        assertArrayEquals(SECRET_V1_RAW.getBytes(StandardCharsets.UTF_8), lookedUpV1.getEncoded());

        assertTrue(provider.findVerificationKey(null).isEmpty());
        assertTrue(provider.findVerificationKey("   ").isEmpty());
        assertTrue(provider.findVerificationKey("v99").isEmpty());
    }

    @Test
    void failsFastWithoutLeakingSecretOnInvalidBase64OrWeakKey() {
        String invalidBase64Secret = "not-valid-base64!@#$%";
        JwtProperties invalidBase64Props = new JwtProperties(
                "instagram-clone",
                Duration.ofMinutes(15),
                Duration.ofDays(7),
                "v1",
                Map.of("v1", invalidBase64Secret)
        );
        IllegalArgumentException invalidBase64Ex = assertThrows(
                IllegalArgumentException.class,
                () -> new ConfigJwtKeyRingProvider(invalidBase64Props)
        );
        assertTrue(invalidBase64Ex.getMessage().contains("v1"));
        assertFalse(invalidBase64Ex.getMessage().contains(invalidBase64Secret));

        String weakSecret = Base64.getEncoder().encodeToString("too-short-key".getBytes(StandardCharsets.UTF_8));
        JwtProperties weakProps = new JwtProperties(
                "instagram-clone",
                Duration.ofMinutes(15),
                Duration.ofDays(7),
                "v1",
                Map.of("v1", weakSecret)
        );
        IllegalArgumentException weakEx = assertThrows(
                IllegalArgumentException.class,
                () -> new ConfigJwtKeyRingProvider(weakProps)
        );
        assertTrue(weakEx.getMessage().contains("v1"));
        assertFalse(weakEx.getMessage().contains(weakSecret));
    }

    @Test
    void loadsApplicationYamlAndIntegratesWithJjwtAccessTokenAdapterForKeyRotation() throws Exception {
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        List<PropertySource<?>> sources = loader.load("application", new ClassPathResource("application.yaml"));
        StandardEnvironment environment = new StandardEnvironment();
        sources.forEach(environment.getPropertySources()::addLast);
        JwtProperties yamlProps = Binder.get(environment).bindOrCreate("app.jwt", JwtProperties.class);

        ConfigJwtKeyRingProvider yamlKeyRing = new ConfigJwtKeyRingProvider(yamlProps);
        assertEquals(yamlProps.activeKeyId(), yamlKeyRing.activeKeyId());
        assertTrue(yamlKeyRing.activeSigningKey().getEncoded().length >= 32);

        IClockProvider clock = () -> Instant.parse("2026-12-10T10:00:00Z");
        JwtProperties v1Props = new JwtProperties(
                "instagram-clone",
                Duration.ofMinutes(15),
                Duration.ofDays(7),
                "v1",
                Map.of("v1", SECRET_V1_B64)
        );
        JwtProperties v2Props = new JwtProperties(
                "instagram-clone",
                Duration.ofMinutes(15),
                Duration.ofDays(7),
                "v2",
                Map.of("v1", SECRET_V1_B64, "v2", SECRET_V2_B64)
        );

        JjwtAccessTokenAdapter v1Issuer = new JjwtAccessTokenAdapter(
                v1Props,
                new ConfigJwtKeyRingProvider(v1Props),
                clock
        );
        JjwtAccessTokenAdapter v2Adapter = new JjwtAccessTokenAdapter(
                v2Props,
                new ConfigJwtKeyRingProvider(v2Props),
                clock
        );

        AuthenticatedPrincipal principal = new AuthenticatedPrincipal(
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                "giahuy",
                Set.of("USER")
        );

        IssuedAccessToken tokenV1 = v1Issuer.issue(principal);
        IssuedAccessToken tokenV2 = v2Adapter.issue(principal);

        assertEquals(principal.userId(), v2Adapter.verifyAndParse(tokenV1.token()).userId());
        assertEquals(principal.userId(), v2Adapter.verifyAndParse(tokenV2.token()).userId());
    }
}
