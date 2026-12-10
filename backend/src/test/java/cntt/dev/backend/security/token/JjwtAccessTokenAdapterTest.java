package cntt.dev.backend.security.token;

import cntt.dev.backend.common.clock.IClockProvider;
import cntt.dev.backend.common.security.AuthenticatedPrincipal;
import cntt.dev.backend.security.config.JwtProperties;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.IncorrectClaimException;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JjwtAccessTokenAdapterTest {

    private static final String ISSUER = "instagram-clone";
    private static final SecretKey KEY_V1 = Keys.hmacShaKeyFor(
            "test-hmac-secret-key-v1-at-least-32-bytes".getBytes(StandardCharsets.UTF_8)
    );
    private static final SecretKey KEY_V2 = Keys.hmacShaKeyFor(
            "test-hmac-secret-key-v2-at-least-32-bytes".getBytes(StandardCharsets.UTF_8)
    );
    private static final SecretKey WRONG_KEY = Keys.hmacShaKeyFor(
            "wrong-hmac-secret-key-at-least-32-bytes!!".getBytes(StandardCharsets.UTF_8)
    );
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Test
    void constructorRejectsNullDependencies() {
        JwtProperties properties = createProperties(Duration.ofMinutes(15));
        InMemoryKeyRingProvider keyRing = new InMemoryKeyRingProvider("v1", Map.of("v1", KEY_V1));
        IClockProvider clock = () -> Instant.parse("2026-12-10T10:00:00Z");

        assertThrows(NullPointerException.class, () -> new JjwtAccessTokenAdapter(null, keyRing, clock));
        assertThrows(NullPointerException.class, () -> new JjwtAccessTokenAdapter(properties, null, clock));
        assertThrows(NullPointerException.class, () -> new JjwtAccessTokenAdapter(properties, keyRing, null));
    }

    @Test
    void issueRejectsNullPrincipalAndInvalidKeyRingState() {
        JwtProperties properties = createProperties(Duration.ofMinutes(15));
        IClockProvider clock = () -> Instant.parse("2026-12-10T10:00:00Z");
        AuthenticatedPrincipal principal = samplePrincipal(Set.of("USER"));

        JjwtAccessTokenAdapter validAdapter = new JjwtAccessTokenAdapter(
                properties,
                new InMemoryKeyRingProvider("v1", Map.of("v1", KEY_V1)),
                clock
        );
        assertThrows(NullPointerException.class, () -> validAdapter.issue(null));

        JjwtAccessTokenAdapter blankKidAdapter = new JjwtAccessTokenAdapter(
                properties,
                new InMemoryKeyRingProvider("  ", Map.of("v1", KEY_V1)),
                clock
        );
        assertThrows(IllegalStateException.class, () -> blankKidAdapter.issue(principal));

        JjwtAccessTokenAdapter nullKeyAdapter = new JjwtAccessTokenAdapter(
                properties,
                new InMemoryKeyRingProvider("v1", Map.of()),
                clock
        );
        assertThrows(IllegalStateException.class, () -> nullKeyAdapter.issue(principal));
    }

    @Test
    void issueAndVerifyRoundTripPreservesSubMinuteTtlAndSecondAlignment() throws Exception {
        Instant now = Instant.parse("2026-12-10T10:00:00.789Z");
        MutableClockProvider clock = new MutableClockProvider(now);
        JwtProperties properties = createProperties(Duration.ofSeconds(45));
        InMemoryKeyRingProvider keyRing = new InMemoryKeyRingProvider("v1", Map.of("v1", KEY_V1));
        JjwtAccessTokenAdapter adapter = new JjwtAccessTokenAdapter(properties, keyRing, clock);

        AuthenticatedPrincipal principal = samplePrincipal(Set.of("USER", "ROLE_ADMIN"));

        IssuedAccessToken first = adapter.issue(principal);
        IssuedAccessToken second = adapter.issue(principal);

        Instant expectedIssuedAt = Instant.parse("2026-12-10T10:00:00Z");
        Instant expectedExpiresAt = Instant.parse("2026-12-10T10:00:45Z");

        assertEquals(expectedExpiresAt, first.expiresAt());
        JsonNode header = decodeHeader(first.token());
        assertEquals("JWT", header.get("typ").asString());
        assertEquals("v1", header.get("kid").asString());

        AccessTokenClaims claims1 = adapter.verifyAndParse(first.token());
        AccessTokenClaims claims2 = adapter.verifyAndParse(second.token());

        assertFalse(claims1.jti().isBlank());
        assertNotEquals(claims1.jti(), claims2.jti());
        assertEquals(principal.userId(), claims1.userId());
        assertEquals(principal.sessionId(), claims1.sessionId());
        assertEquals(principal.username(), claims1.username());
        assertEquals(Set.of("USER", "ADMIN"), claims1.roles());
        assertThrows(UnsupportedOperationException.class, () -> claims1.roles().add("MODERATOR"));
        assertEquals(expectedIssuedAt, claims1.issuedAt());
        assertEquals(expectedExpiresAt, claims1.expiresAt());
        assertEquals(first.expiresAt(), claims1.expiresAt());
        assertEquals(Duration.ofSeconds(45), Duration.between(claims1.issuedAt(), claims1.expiresAt()));

        AuthenticatedPrincipal emptyRolesPrincipal = samplePrincipal(Set.of());
        IssuedAccessToken emptyRolesToken = adapter.issue(emptyRolesPrincipal);
        AccessTokenClaims emptyRolesClaims = adapter.verifyAndParse(emptyRolesToken.token());
        assertTrue(emptyRolesClaims.roles().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> emptyRolesClaims.roles().add("USER"));
    }

    @Test
    void supportsZeroDowntimeKeyRotationAndRejectsRetiredKeys() throws Exception {
        MutableClockProvider clock = new MutableClockProvider(Instant.parse("2026-12-10T10:00:00Z"));
        JwtProperties properties = createProperties(Duration.ofMinutes(15));
        InMemoryKeyRingProvider keyRing = new InMemoryKeyRingProvider(
                "v1",
                Map.of("v1", KEY_V1, "v2", KEY_V2)
        );
        JjwtAccessTokenAdapter adapter = new JjwtAccessTokenAdapter(properties, keyRing, clock);

        AuthenticatedPrincipal principal = samplePrincipal(Set.of("USER"));
        IssuedAccessToken tokenV1 = adapter.issue(principal);

        // Rotate active signing key while retaining v1 for verification
        keyRing.setActiveKeyId("v2");
        IssuedAccessToken tokenV2 = adapter.issue(principal);

        assertEquals("v1", decodeHeader(tokenV1.token()).get("kid").asString());
        assertEquals("v2", decodeHeader(tokenV2.token()).get("kid").asString());
        assertEquals(principal.userId(), adapter.verifyAndParse(tokenV1.token()).userId());
        assertEquals(principal.userId(), adapter.verifyAndParse(tokenV2.token()).userId());

        // Retire v1 from verification key ring
        keyRing.removeVerificationKey("v1");
        assertThrows(UnsupportedJwtException.class, () -> adapter.verifyAndParse(tokenV1.token()));
        assertEquals(principal.userId(), adapter.verifyAndParse(tokenV2.token()).userId());
    }

    @Test
    void enforcesDeterministicExpirationViaClockProvider() {
        Instant issuedAt = Instant.parse("2026-12-10T10:00:00Z");
        MutableClockProvider clock = new MutableClockProvider(issuedAt);
        JwtProperties properties = createProperties(Duration.ofMinutes(5));
        InMemoryKeyRingProvider keyRing = new InMemoryKeyRingProvider("v1", Map.of("v1", KEY_V1));
        JjwtAccessTokenAdapter adapter = new JjwtAccessTokenAdapter(properties, keyRing, clock);

        IssuedAccessToken issued = adapter.issue(samplePrincipal(Set.of("USER")));
        Instant expiresAt = issued.expiresAt();

        clock.setNow(expiresAt.minusMillis(1));
        assertEquals(expiresAt, adapter.verifyAndParse(issued.token()).expiresAt());

        clock.setNow(expiresAt);
        assertThrows(ExpiredJwtException.class, () -> adapter.verifyAndParse(issued.token()));

        clock.setNow(expiresAt.plusSeconds(1));
        assertThrows(ExpiredJwtException.class, () -> adapter.verifyAndParse(issued.token()));
    }

    @Test
    void rejectsTamperedMalformedWrongIssuerMissingKidAndUnsignedTokens() {
        Instant now = Instant.parse("2026-12-10T10:00:00Z");
        MutableClockProvider clock = new MutableClockProvider(now);
        JwtProperties properties = createProperties(Duration.ofMinutes(15));
        InMemoryKeyRingProvider keyRing = new InMemoryKeyRingProvider("v1", Map.of("v1", KEY_V1));
        JjwtAccessTokenAdapter adapter = new JjwtAccessTokenAdapter(properties, keyRing, clock);

        assertThrows(IllegalArgumentException.class, () -> adapter.verifyAndParse(null));
        assertThrows(IllegalArgumentException.class, () -> adapter.verifyAndParse("   "));
        assertThrows(MalformedJwtException.class, () -> adapter.verifyAndParse("not.a.jwt"));

        IssuedAccessToken valid = adapter.issue(samplePrincipal(Set.of("USER")));
        String[] parts = valid.token().split("\\.");
        String tamperedPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                "{\"sub\":\"hacker\"}".getBytes(StandardCharsets.UTF_8)
        );
        String tamperedJwt = parts[0] + "." + tamperedPayload + "." + parts[2];
        assertThrows(SignatureException.class, () -> adapter.verifyAndParse(tamperedJwt));

        String wrongKeyJwt = baseValidBuilder(now)
                .header().keyId("v1").and()
                .signWith(WRONG_KEY)
                .compact();
        assertThrows(SignatureException.class, () -> adapter.verifyAndParse(wrongKeyJwt));

        String wrongIssuerJwt = baseValidBuilder(now)
                .header().keyId("v1").and()
                .issuer("other-issuer")
                .signWith(KEY_V1)
                .compact();
        assertThrows(IncorrectClaimException.class, () -> adapter.verifyAndParse(wrongIssuerJwt));

        String missingKidJwt = baseValidBuilder(now)
                .signWith(KEY_V1)
                .compact();
        assertThrows(MalformedJwtException.class, () -> adapter.verifyAndParse(missingKidJwt));

        String headerAlgNone = Base64.getUrlEncoder().withoutPadding().encodeToString(
                "{\"alg\":\"none\",\"typ\":\"JWT\",\"kid\":\"v1\"}".getBytes(StandardCharsets.UTF_8)
        );
        String unsignedJwt = headerAlgNone + "." + parts[1] + ".";
        assertThrows(UnsupportedJwtException.class, () -> adapter.verifyAndParse(unsignedJwt));
    }

    @Test
    void rejectsMissingRequiredClaimsNonStringClaimsInvalidTimestampsAndMalformedRoles() {
        Instant now = Instant.parse("2026-12-10T10:00:00Z");
        MutableClockProvider clock = new MutableClockProvider(now);
        JwtProperties properties = createProperties(Duration.ofMinutes(15));
        InMemoryKeyRingProvider keyRing = new InMemoryKeyRingProvider("v1", Map.of("v1", KEY_V1));
        JjwtAccessTokenAdapter adapter = new JjwtAccessTokenAdapter(properties, keyRing, clock);

        String missingJti = Jwts.builder()
                .header().keyId("v1").and()
                .issuer(ISSUER)
                .subject("user-1")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(60)))
                .claim("sessionId", "session-1")
                .claim("username", "giahuy")
                .claim("roles", List.of("USER"))
                .signWith(KEY_V1)
                .compact();
        assertThrows(MalformedJwtException.class, () -> adapter.verifyAndParse(missingJti));

        String missingSub = Jwts.builder()
                .header().keyId("v1").and()
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(60)))
                .claim("sessionId", "session-1")
                .claim("username", "giahuy")
                .claim("roles", List.of("USER"))
                .signWith(KEY_V1)
                .compact();
        assertThrows(MalformedJwtException.class, () -> adapter.verifyAndParse(missingSub));

        String missingSessionId = Jwts.builder()
                .header().keyId("v1").and()
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .subject("user-1")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(60)))
                .claim("username", "giahuy")
                .claim("roles", List.of("USER"))
                .signWith(KEY_V1)
                .compact();
        assertThrows(MalformedJwtException.class, () -> adapter.verifyAndParse(missingSessionId));

        String missingUsername = Jwts.builder()
                .header().keyId("v1").and()
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .subject("user-1")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(60)))
                .claim("sessionId", "session-1")
                .claim("roles", List.of("USER"))
                .signWith(KEY_V1)
                .compact();
        assertThrows(MalformedJwtException.class, () -> adapter.verifyAndParse(missingUsername));

        String missingRoles = Jwts.builder()
                .header().keyId("v1").and()
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .subject("user-1")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(60)))
                .claim("sessionId", "session-1")
                .claim("username", "giahuy")
                .signWith(KEY_V1)
                .compact();
        assertThrows(MalformedJwtException.class, () -> adapter.verifyAndParse(missingRoles));

        String missingIat = Jwts.builder()
                .header().keyId("v1").and()
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .subject("user-1")
                .expiration(Date.from(now.plusSeconds(60)))
                .claim("sessionId", "session-1")
                .claim("username", "giahuy")
                .claim("roles", List.of("USER"))
                .signWith(KEY_V1)
                .compact();
        assertThrows(MalformedJwtException.class, () -> adapter.verifyAndParse(missingIat));

        String missingExp = Jwts.builder()
                .header().keyId("v1").and()
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .subject("user-1")
                .issuedAt(Date.from(now))
                .claim("sessionId", "session-1")
                .claim("username", "giahuy")
                .claim("roles", List.of("USER"))
                .signWith(KEY_V1)
                .compact();
        assertThrows(MalformedJwtException.class, () -> adapter.verifyAndParse(missingExp));

        String nonStringSessionId = baseValidBuilder(now)
                .header().keyId("v1").and()
                .claim("sessionId", 12345)
                .signWith(KEY_V1)
                .compact();
        assertThrows(MalformedJwtException.class, () -> adapter.verifyAndParse(nonStringSessionId));

        String expEqualToIat = baseValidBuilder(now)
                .header().keyId("v1").and()
                .issuedAt(Date.from(now.plusSeconds(60)))
                .expiration(Date.from(now.plusSeconds(60)))
                .signWith(KEY_V1)
                .compact();
        assertThrows(MalformedJwtException.class, () -> adapter.verifyAndParse(expEqualToIat));

        String expBeforeIat = baseValidBuilder(now)
                .header().keyId("v1").and()
                .issuedAt(Date.from(now.plusSeconds(120)))
                .expiration(Date.from(now.plusSeconds(60)))
                .signWith(KEY_V1)
                .compact();
        assertThrows(MalformedJwtException.class, () -> adapter.verifyAndParse(expBeforeIat));

        String rolesAsString = baseValidBuilder(now)
                .header().keyId("v1").and()
                .claim("roles", "USER")
                .signWith(KEY_V1)
                .compact();
        assertThrows(MalformedJwtException.class, () -> adapter.verifyAndParse(rolesAsString));

        String rolesWithNumber = baseValidBuilder(now)
                .header().keyId("v1").and()
                .claim("roles", List.of(123))
                .signWith(KEY_V1)
                .compact();
        assertThrows(MalformedJwtException.class, () -> adapter.verifyAndParse(rolesWithNumber));

        String rolesWithNull = baseValidBuilder(now)
                .header().keyId("v1").and()
                .claim("roles", java.util.Arrays.asList("USER", null))
                .signWith(KEY_V1)
                .compact();
        assertThrows(MalformedJwtException.class, () -> adapter.verifyAndParse(rolesWithNull));

        String rolesWithBlank = baseValidBuilder(now)
                .header().keyId("v1").and()
                .claim("roles", List.of("  "))
                .signWith(KEY_V1)
                .compact();
        assertThrows(MalformedJwtException.class, () -> adapter.verifyAndParse(rolesWithBlank));
    }

    private static JwtBuilder baseValidBuilder(Instant now) {
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .subject("user-1")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(300)))
                .claim("sessionId", "session-1")
                .claim("username", "giahuy")
                .claim("roles", List.of("USER"));
    }

    private static JwtProperties createProperties(Duration accessTokenExpiration) {
        return new JwtProperties(
                ISSUER,
                accessTokenExpiration,
                Duration.ofDays(7),
                "v1",
                Map.of("v1", "dummy-secret-configured-in-keyring")
        );
    }

    private static AuthenticatedPrincipal samplePrincipal(Set<String> roles) {
        return new AuthenticatedPrincipal(
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                "giahuy",
                roles
        );
    }

    private static JsonNode decodeHeader(String jwt) throws Exception {
        String headerPart = jwt.split("\\.")[0];
        byte[] decoded = Base64.getUrlDecoder().decode(headerPart);
        return OBJECT_MAPPER.readTree(decoded);
    }

    private static final class MutableClockProvider implements IClockProvider {
        private final AtomicReference<Instant> now;

        private MutableClockProvider(Instant initial) {
            this.now = new AtomicReference<>(initial);
        }

        @Override
        public Instant now() {
            return now.get();
        }

        private void setNow(Instant next) {
            now.set(next);
        }
    }

    private static final class InMemoryKeyRingProvider implements IJwtKeyRingProvider {
        private final AtomicReference<String> activeKeyId;
        private final Map<String, SecretKey> verificationKeys;

        private InMemoryKeyRingProvider(String activeKeyId, Map<String, SecretKey> verificationKeys) {
            this.activeKeyId = new AtomicReference<>(activeKeyId);
            this.verificationKeys = new LinkedHashMap<>(verificationKeys);
        }

        @Override
        public String activeKeyId() {
            return activeKeyId.get();
        }

        @Override
        public SecretKey activeSigningKey() {
            return verificationKeys.get(activeKeyId.get());
        }

        @Override
        public Optional<SecretKey> findVerificationKey(String keyId) {
            return Optional.ofNullable(verificationKeys.get(keyId));
        }

        private void setActiveKeyId(String keyId) {
            activeKeyId.set(keyId);
        }

        private void removeVerificationKey(String keyId) {
            verificationKeys.remove(keyId);
        }
    }
}
