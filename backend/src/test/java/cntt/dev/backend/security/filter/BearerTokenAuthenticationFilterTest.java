package cntt.dev.backend.security.filter;

import cntt.dev.backend.common.exception.CommonErrorCode;
import cntt.dev.backend.common.security.AuthenticatedPrincipal;
import cntt.dev.backend.security.config.JwtProperties;
import cntt.dev.backend.security.token.AccessTokenClaims;
import cntt.dev.backend.security.token.ConfigJwtKeyRingConfig;
import cntt.dev.backend.security.token.IAccessTokenVerifier;
import cntt.dev.backend.security.token.IssuedAccessToken;
import cntt.dev.backend.security.token.JjwtIAccessTokenAdapter;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BearerTokenAuthenticationFilterTest {

    private static final String TEST_SECRET = Base64.getEncoder()
            .encodeToString("test-hmac-secret-key-at-least-32-bytes-long".getBytes(StandardCharsets.UTF_8));

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final JsonAuthenticationEntryPoint entryPoint = new JsonAuthenticationEntryPoint(objectMapper);
    private final JjwtIAccessTokenAdapter tokenAdapter = createTokenAdapter();

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void constructorRejectsNullDependencies() {
        assertThrows(NullPointerException.class, () -> new BearerTokenAuthenticationFilter(null, entryPoint));
        assertThrows(NullPointerException.class, () -> new BearerTokenAuthenticationFilter(tokenAdapter, null));
    }

    @Test
    void missingAuthorizationHeaderContinuesChainWithoutAuthentication() throws Exception {
        AtomicBoolean verifierCalled = new AtomicBoolean(false);
        IAccessTokenVerifier verifier = raw -> {
            verifierCalled.set(true);
            return null;
        };
        BearerTokenAuthenticationFilter filter = new BearerTokenAuthenticationFilter(verifier, entryPoint);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/posts");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

        assertTrue(chainCalled.get());
        assertFalse(verifierCalled.get());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        assertEquals(200, response.getStatus());
    }

    @Test
    void nonBearerAuthorizationHeaderContinuesChainWithoutInvokingVerifier() throws Exception {
        for (String header : new String[]{"Basic dXNlcjpwYXNz", "BearerToken abc"}) {
            AtomicBoolean verifierCalled = new AtomicBoolean(false);
            IAccessTokenVerifier verifier = raw -> {
                verifierCalled.set(true);
                return null;
            };
            BearerTokenAuthenticationFilter filter = new BearerTokenAuthenticationFilter(verifier, entryPoint);
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/posts");
            request.addHeader(HttpHeaders.AUTHORIZATION, header);
            MockHttpServletResponse response = new MockHttpServletResponse();
            AtomicBoolean chainCalled = new AtomicBoolean(false);

            filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

            assertTrue(chainCalled.get());
            assertFalse(verifierCalled.get());
            assertNull(SecurityContextHolder.getContext().getAuthentication());
            assertEquals(200, response.getStatus());
        }
    }

    @Test
    void validBearerTokenPopulatesSecurityContextAndInvokesChain() throws Exception {
        String userId = UUID.randomUUID().toString();
        String sessionId = UUID.randomUUID().toString();
        AuthenticatedPrincipal expectedPrincipal = new AuthenticatedPrincipal(
                userId,
                sessionId,
                "giahuy",
                Set.of("USER", "ROLE_ADMIN")
        );
        IssuedAccessToken issued = tokenAdapter.issue(expectedPrincipal);

        BearerTokenAuthenticationFilter filter = new BearerTokenAuthenticationFilter(tokenAdapter, entryPoint);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");
        request.setRemoteAddr("10.0.0.12");
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + issued.token());
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicReference<Authentication> capturedAuth = new AtomicReference<>();
        filter.doFilter(request, response, (req, res) -> capturedAuth.set(SecurityContextHolder.getContext().getAuthentication()));

        Authentication auth = capturedAuth.get();
        assertNotNull(auth);
        assertTrue(auth.isAuthenticated());
        assertNull(auth.getCredentials());
        AuthenticatedPrincipal actualPrincipal = assertInstanceOf(AuthenticatedPrincipal.class, auth.getPrincipal());
        assertEquals(userId, actualPrincipal.userId());
        assertEquals(sessionId, actualPrincipal.sessionId());
        assertEquals("giahuy", actualPrincipal.username());
        assertEquals(Set.of("USER", "ADMIN"), actualPrincipal.roles());
        assertEquals(
                Set.of("ROLE_USER", "ROLE_ADMIN"),
                auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).collect(java.util.stream.Collectors.toSet())
        );
        assertInstanceOf(WebAuthenticationDetails.class, auth.getDetails());
    }

    @Test
    void caseInsensitiveBearerSchemeAndExtraWhitespaceSucceed() throws Exception {
        String userId = UUID.randomUUID().toString();
        String sessionId = UUID.randomUUID().toString();
        IssuedAccessToken issued = tokenAdapter.issue(
                new AuthenticatedPrincipal(userId, sessionId, "huy", Set.of("USER"))
        );

        BearerTokenAuthenticationFilter filter = new BearerTokenAuthenticationFilter(tokenAdapter, entryPoint);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");
        request.addHeader(HttpHeaders.AUTHORIZATION, "  bearer   " + issued.token() + "  ");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> {
            chainCalled.set(true);
            assertNotNull(SecurityContextHolder.getContext().getAuthentication());
        });

        assertTrue(chainCalled.get());
        assertEquals(200, response.getStatus());
    }

    @Test
    void blankBearerTokenReturns401JsonAndStopsChain() throws Exception {
        for (String header : new String[]{"Bearer", "Bearer   "}) {
            seedDirtyAuthentication();
            BearerTokenAuthenticationFilter filter = new BearerTokenAuthenticationFilter(tokenAdapter, entryPoint);
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");
            request.addHeader(HttpHeaders.AUTHORIZATION, header);
            MockHttpServletResponse response = new MockHttpServletResponse();
            AtomicBoolean chainCalled = new AtomicBoolean(false);

            filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

            assertFalse(chainCalled.get());
            assertNull(SecurityContextHolder.getContext().getAuthentication());
            assertUnauthorizedJsonResponse(response);
        }
    }

    @Test
    void tamperedOrMalformedJwtReturns401JsonAndStopsChain() throws Exception {
        seedDirtyAuthentication();
        BearerTokenAuthenticationFilter filter = new BearerTokenAuthenticationFilter(tokenAdapter, entryPoint);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer not.a.valid.jwt");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

        assertFalse(chainCalled.get());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        assertUnauthorizedJsonResponse(response);
    }

    @Test
    void expiredJwtReturns401JsonAndStopsChain() throws Exception {
        IAccessTokenVerifier expiredVerifier = raw -> {
            throw new ExpiredJwtException(null, null, "internal expiry details");
        };
        BearerTokenAuthenticationFilter filter = new BearerTokenAuthenticationFilter(expiredVerifier, entryPoint);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer expired-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

        assertFalse(chainCalled.get());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        assertUnauthorizedJsonResponse(response);
        assertFalse(response.getContentAsString().contains("internal expiry details"));
    }

    @Test
    void nullOrIncompleteClaimsReturn401JsonAndStopChain() throws Exception {
        String validId = UUID.randomUUID().toString();
        Instant now = Instant.now();
        AccessTokenClaims[] invalidClaims = new AccessTokenClaims[]{
                null,
                new AccessTokenClaims("jti", null, validId, "huy", Set.of("USER"), now, now.plusSeconds(60)),
                new AccessTokenClaims("jti", "  ", validId, "huy", Set.of("USER"), now, now.plusSeconds(60)),
                new AccessTokenClaims("jti", validId, null, "huy", Set.of("USER"), now, now.plusSeconds(60)),
                new AccessTokenClaims("jti", validId, "  ", "huy", Set.of("USER"), now, now.plusSeconds(60)),
                new AccessTokenClaims("jti", validId, validId, null, Set.of("USER"), now, now.plusSeconds(60)),
                new AccessTokenClaims("jti", validId, validId, "  ", Set.of("USER"), now, now.plusSeconds(60))
        };

        for (AccessTokenClaims claims : invalidClaims) {
            BearerTokenAuthenticationFilter filter = new BearerTokenAuthenticationFilter(raw -> claims, entryPoint);
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");
            request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer token");
            MockHttpServletResponse response = new MockHttpServletResponse();
            AtomicBoolean chainCalled = new AtomicBoolean(false);

            filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

            assertFalse(chainCalled.get());
            assertNull(SecurityContextHolder.getContext().getAuthentication());
            assertUnauthorizedJsonResponse(response);
        }
    }

    @Test
    void preExistingAuthenticationIsPreservedWithoutCallingVerifier() throws Exception {
        Authentication existingAuth = UsernamePasswordAuthenticationToken.authenticated(
                "pre-authenticated",
                null,
                Set.of(new SimpleGrantedAuthority("ROLE_USER"))
        );
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(existingAuth);
        SecurityContextHolder.setContext(context);

        AtomicBoolean verifierCalled = new AtomicBoolean(false);
        IAccessTokenVerifier verifier = raw -> {
            verifierCalled.set(true);
            throw new JwtException("should not be called");
        };
        BearerTokenAuthenticationFilter filter = new BearerTokenAuthenticationFilter(verifier, entryPoint);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer ignored-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

        assertTrue(chainCalled.get());
        assertFalse(verifierCalled.get());
        assertSame(existingAuth, SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void downstreamIllegalArgumentExceptionPropagatesAfterAuthentication() throws Exception {
        IssuedAccessToken issued = tokenAdapter.issue(
                new AuthenticatedPrincipal(UUID.randomUUID().toString(), UUID.randomUUID().toString(), "huy", Set.of("USER"))
        );
        BearerTokenAuthenticationFilter filter = new BearerTokenAuthenticationFilter(tokenAdapter, entryPoint);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/posts");
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + issued.token());
        MockHttpServletResponse response = new MockHttpServletResponse();

        FilterChain failingChain = (req, res) -> {
            throw new IllegalArgumentException("downstream validation error");
        };

        IllegalArgumentException thrown = assertThrows(
                IllegalArgumentException.class,
                () -> filter.doFilter(request, response, failingChain)
        );
        assertEquals("downstream validation error", thrown.getMessage());
        assertEquals(200, response.getStatus());
    }

    private static JjwtIAccessTokenAdapter createTokenAdapter() {
        JwtProperties properties = new JwtProperties(
                "instagram-clone",
                Duration.ofMinutes(15),
                Duration.ofDays(7),
                "v1",
                Map.of("v1", TEST_SECRET)
        );
        return new JjwtIAccessTokenAdapter(properties, new ConfigJwtKeyRingConfig(properties));
    }

    private static void seedDirtyAuthentication() {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new AnonymousAuthenticationToken(
                "test-key",
                "anonymousUser",
                Set.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))
        ));
        SecurityContextHolder.setContext(context);
    }

    private void assertUnauthorizedJsonResponse(MockHttpServletResponse response) throws Exception {
        assertEquals(401, response.getStatus());
        assertTrue(response.getContentType().startsWith("application/json"));
        JsonNode body = objectMapper.readTree(response.getContentAsByteArray());
        assertFalse(body.get("success").asBoolean());
        assertEquals(CommonErrorCode.UNAUTHORIZED.getCode(), body.get("code").asString());
        assertEquals(CommonErrorCode.UNAUTHORIZED.getDefaultMessage(), body.get("message").asString());
    }
}
