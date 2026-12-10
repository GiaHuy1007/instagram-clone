package cntt.dev.backend.security.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtPropertiesTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(TestJwtConfig.class);

    @Test
    void bindsFromApplicationYaml() throws Exception {
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        List<PropertySource<?>> sources = loader.load("application", new ClassPathResource("application.yaml"));
        StandardEnvironment environment = new StandardEnvironment();
        sources.forEach(environment.getPropertySources()::addLast);

        JwtProperties props = Binder.get(environment)
                .bindOrCreate("app.jwt", JwtProperties.class);

        assertEquals("instagram-clone", props.issuer());
        assertEquals(Duration.ofMinutes(15), props.accessTokenExpiration());
        assertEquals(Duration.ofDays(7), props.refreshTokenExpiration());
        assertEquals("v1", props.activeKeyId());
        assertTrue(props.keys().containsKey("v1"));
        String activeSecret = props.keys().get("v1");
        assertFalse(activeSecret.isBlank());
        assertFalse(activeSecret.contains("${"));
        assertTrue(Base64.getDecoder().decode(activeSecret).length >= 32);
    }

    @Test
    void failsContextStartupWhenActiveKeyIdNotInKeys() {
        contextRunner
                .withPropertyValues(
                        "app.jwt.issuer=instagram-clone",
                        "app.jwt.access-token-expiration=15m",
                        "app.jwt.refresh-token-expiration=7d",
                        "app.jwt.active-key-id=v2",
                        "app.jwt.keys.v1=secret-key-v1"
                )
                .run(context -> assertNotNull(context.getStartupFailure()));
    }

    @Test
    void bindsMultipleKeysForKeyRotationViaSpringContext() {
        contextRunner
                .withPropertyValues(
                        "app.jwt.issuer=instagram-clone",
                        "app.jwt.access-token-expiration=15m",
                        "app.jwt.refresh-token-expiration=7d",
                        "app.jwt.active-key-id=v2",
                        "app.jwt.keys.v1=secret-key-v1",
                        "app.jwt.keys.v2=secret-key-v2"
                )
                .run(context -> {
                    assertNotNull(context.getBean(JwtProperties.class));
                    JwtProperties props = context.getBean(JwtProperties.class);
                    assertEquals("instagram-clone", props.issuer());
                    assertEquals(Duration.ofMinutes(15), props.accessTokenExpiration());
                    assertEquals(Duration.ofDays(7), props.refreshTokenExpiration());
                    assertEquals("v2", props.activeKeyId());
                    assertEquals(Map.of("v1", "secret-key-v1", "v2", "secret-key-v2"), props.keys());
                });
    }

    @Test
    void trimsValuesAndReturnsImmutableKeysMap() {
        Map<String, String> source = new HashMap<>();
        source.put(" v1 ", " secret-1 ");
        source.put("v2", "secret-2");

        JwtProperties props = new JwtProperties(
                " instagram-clone ",
                Duration.ofMinutes(15),
                Duration.ofDays(7),
                " v1 ",
                source
        );

        source.put("v3", "mutated");

        assertEquals("instagram-clone", props.issuer());
        assertEquals("v1", props.activeKeyId());
        assertEquals(Map.of("v1", "secret-1", "v2", "secret-2"), props.keys());
        assertThrows(UnsupportedOperationException.class, () -> props.keys().put("v4", "x"));
    }

    @Test
    void rejectsInvalidIssuerAndExpirations() {
        Map<String, String> validKeys = Map.of("v1", "secret-1");

        assertThrows(IllegalArgumentException.class, () ->
                new JwtProperties(null, Duration.ofMinutes(15), Duration.ofDays(7), "v1", validKeys));
        assertThrows(IllegalArgumentException.class, () ->
                new JwtProperties("  ", Duration.ofMinutes(15), Duration.ofDays(7), "v1", validKeys));
        assertThrows(IllegalArgumentException.class, () ->
                new JwtProperties("iss", null, Duration.ofDays(7), "v1", validKeys));
        assertThrows(IllegalArgumentException.class, () ->
                new JwtProperties("iss", Duration.ZERO, Duration.ofDays(7), "v1", validKeys));
        assertThrows(IllegalArgumentException.class, () ->
                new JwtProperties("iss", Duration.ofSeconds(-1), Duration.ofDays(7), "v1", validKeys));
        assertThrows(IllegalArgumentException.class, () ->
                new JwtProperties("iss", Duration.ofMinutes(15), null, "v1", validKeys));
        assertThrows(IllegalArgumentException.class, () ->
                new JwtProperties("iss", Duration.ofMinutes(15), Duration.ZERO, "v1", validKeys));
        assertThrows(IllegalArgumentException.class, () ->
                new JwtProperties("iss", Duration.ofMinutes(15), Duration.ofMinutes(-5), "v1", validKeys));
    }

    @Test
    void rejectsInvalidKeyRingConfiguration() {
        Map<String, String> blankKid = new HashMap<>();
        blankKid.put(" ", "secret");

        Map<String, String> blankSecret = new HashMap<>();
        blankSecret.put("v1", "   ");

        Map<String, String> duplicateAfterTrim = new LinkedHashMap<>();
        duplicateAfterTrim.put("v1", "secret-1");
        duplicateAfterTrim.put(" v1 ", "secret-2");

        assertThrows(IllegalArgumentException.class, () ->
                new JwtProperties("iss", Duration.ofMinutes(15), Duration.ofDays(7), " ", Map.of("v1", "s")));
        assertThrows(IllegalArgumentException.class, () ->
                new JwtProperties("iss", Duration.ofMinutes(15), Duration.ofDays(7), "v1", null));
        assertThrows(IllegalArgumentException.class, () ->
                new JwtProperties("iss", Duration.ofMinutes(15), Duration.ofDays(7), "v1", Map.of()));
        assertThrows(IllegalArgumentException.class, () ->
                new JwtProperties("iss", Duration.ofMinutes(15), Duration.ofDays(7), "v1", blankKid));
        assertThrows(IllegalArgumentException.class, () ->
                new JwtProperties("iss", Duration.ofMinutes(15), Duration.ofDays(7), "v1", blankSecret));
        assertThrows(IllegalArgumentException.class, () ->
                new JwtProperties("iss", Duration.ofMinutes(15), Duration.ofDays(7), "v2", Map.of("v1", "s")));
        assertThrows(IllegalArgumentException.class, () ->
                new JwtProperties("iss", Duration.ofMinutes(15), Duration.ofDays(7), "v1", duplicateAfterTrim));
    }

    @Test
    void toStringRedactsSecrets() {
        JwtProperties props = new JwtProperties(
                "instagram-clone",
                Duration.ofMinutes(15),
                Duration.ofDays(7),
                "v2",
                Map.of("v1", "super-secret-v1", "v2", "super-secret-v2")
        );

        String rendered = props.toString();
        assertTrue(rendered.contains("v1"));
        assertTrue(rendered.contains("v2"));
        assertFalse(rendered.contains("super-secret-v1"));
        assertFalse(rendered.contains("super-secret-v2"));
    }

    @Configuration
    @EnableConfigurationProperties(JwtProperties.class)
    static class TestJwtConfig {
    }
}
