package cntt.dev.backend.security.token;

import cntt.dev.backend.common.clock.IClockProvider;
import cntt.dev.backend.common.security.AuthenticatedPrincipal;
import cntt.dev.backend.security.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwsHeader;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.LocatorAdapter;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.UnsupportedJwtException;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.security.Key;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Component
public class JjwtAccessTokenAdapter implements IAccessTokenIssuer, IAccessTokenVerifier {
    private static final String CLAIM_SESSION_ID = "sessionId";
    private static final String CLAIM_USERNAME = "username";
    private static final String CLAIM_ROLES = "roles";

    private final JwtProperties jwtProperties;
    private final IJwtKeyRingProvider keyRingProvider;
    private final IClockProvider clockProvider;
    private final JwtParser jwtParser;

    public JjwtAccessTokenAdapter(
            JwtProperties jwtProperties,
            IJwtKeyRingProvider keyRingProvider,
            IClockProvider clockProvider
    ) {
        this.jwtProperties = Objects.requireNonNull(jwtProperties, "jwtProperties must not be null");
        this.keyRingProvider = Objects.requireNonNull(keyRingProvider, "keyRingProvider must not be null");
        this.clockProvider = Objects.requireNonNull(clockProvider, "clockProvider must not be null");
        this.jwtParser = Jwts.parser()
                .requireIssuer(this.jwtProperties.issuer())
                .clock(() -> Date.from(requireNow()))
                .keyLocator(new KeyRingLocator(this.keyRingProvider))
                .build();
    }

    @Override
    public IssuedAccessToken issue(AuthenticatedPrincipal principal) {
        Objects.requireNonNull(principal, "principal must not be null");

        String rawKeyId = keyRingProvider.activeKeyId();
        if (rawKeyId == null || rawKeyId.isBlank()) {
            throw new IllegalStateException("Active JWT key id must not be blank");
        }
        String keyId = rawKeyId.trim();

        SecretKey signingKey = keyRingProvider.activeSigningKey();
        if (signingKey == null) {
            throw new IllegalStateException("Active JWT signing key must not be null");
        }

        // Align timestamps to whole seconds to match RFC 7519 NumericDate serialization
        Instant issuedAt = requireNow().truncatedTo(ChronoUnit.SECONDS);
        Instant expiresAt = issuedAt.plus(jwtProperties.accessTokenExpiration()).truncatedTo(ChronoUnit.SECONDS);
        if (!expiresAt.isAfter(issuedAt)) {
            expiresAt = issuedAt.plusSeconds(1);
        }

        String jti = UUID.randomUUID().toString();
        String token = Jwts.builder()
                .header()
                .type("JWT")
                .keyId(keyId)
                .and()
                .id(jti)
                .issuer(jwtProperties.issuer())
                .subject(principal.userId())
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(expiresAt))
                .claim(CLAIM_SESSION_ID, principal.sessionId())
                .claim(CLAIM_USERNAME, principal.username())
                .claim(CLAIM_ROLES, List.copyOf(principal.roles()))
                .signWith(signingKey)
                .compact();

        return new IssuedAccessToken(token, expiresAt);
    }

    @Override
    public AccessTokenClaims verifyAndParse(String rawJwt) {
        if (rawJwt == null || rawJwt.isBlank()) {
            throw new IllegalArgumentException("rawJwt must not be blank");
        }

        Jws<Claims> jws = jwtParser.parseSignedClaims(rawJwt);
        Claims payload = jws.getPayload();

        String jti = requireStringClaim(payload, Claims.ID);
        String userId = requireStringClaim(payload, Claims.SUBJECT);
        String sessionId = requireStringClaim(payload, CLAIM_SESSION_ID);
        String username = requireStringClaim(payload, CLAIM_USERNAME);
        Set<String> roles = extractRoles(payload);

        Date issuedAtDate = payload.getIssuedAt();
        if (issuedAtDate == null) {
            throw new MalformedJwtException("Missing required claim: " + Claims.ISSUED_AT);
        }
        Date expiresAtDate = payload.getExpiration();
        if (expiresAtDate == null) {
            throw new MalformedJwtException("Missing required claim: " + Claims.EXPIRATION);
        }

        Instant issuedAt = issuedAtDate.toInstant();
        Instant expiresAt = expiresAtDate.toInstant();
        if (!expiresAt.isAfter(issuedAt)) {
            throw new MalformedJwtException("Claim exp must be after iat");
        }
        if (!requireNow().isBefore(expiresAt)) {
            throw new ExpiredJwtException(jws.getHeader(), payload, "JWT expired at " + expiresAt);
        }

        return new AccessTokenClaims(jti, userId, sessionId, username, roles, issuedAt, expiresAt);
    }

    private Instant requireNow() {
        Instant now = clockProvider.now();
        if (now == null) {
            throw new IllegalStateException("clockProvider.now() must not be null");
        }
        return now;
    }

    private static String requireStringClaim(Claims payload, String claimName) {
        Object raw = payload.get(claimName);
        if (!(raw instanceof String value) || value.isBlank()) {
            throw new MalformedJwtException("Missing or invalid required claim: " + claimName);
        }
        return value.trim();
    }

    private static Set<String> extractRoles(Claims payload) {
        Object rawRoles = payload.get(CLAIM_ROLES);
        if (rawRoles == null) {
            throw new MalformedJwtException("Missing required claim: " + CLAIM_ROLES);
        }
        if (!(rawRoles instanceof Collection<?> roleCollection)) {
            throw new MalformedJwtException("Invalid claim: " + CLAIM_ROLES + " must be a collection of strings");
        }

        Set<String> roles = new LinkedHashSet<>(roleCollection.size());
        for (Object item : roleCollection) {
            if (!(item instanceof String role) || role.isBlank()) {
                throw new MalformedJwtException("Invalid entry in claim: " + CLAIM_ROLES);
            }
            roles.add(role.trim());
        }
        return Collections.unmodifiableSet(roles);
    }

    private static final class KeyRingLocator extends LocatorAdapter<Key> {
        private final IJwtKeyRingProvider keyRingProvider;

        private KeyRingLocator(IJwtKeyRingProvider keyRingProvider) {
            this.keyRingProvider = keyRingProvider;
        }

        @Override
        protected Key locate(JwsHeader header) {
            String keyId = header.getKeyId();
            if (keyId == null || keyId.isBlank()) {
                throw new MalformedJwtException("Missing required JWT header: kid");
            }
            return keyRingProvider.findVerificationKey(keyId)
                    .orElseThrow(() -> new UnsupportedJwtException("Unknown JWT key id"));
        }
    }
}
