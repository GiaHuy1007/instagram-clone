package cntt.dev.backend.security.config;

import cntt.dev.backend.common.exception.CommonErrorCode;
import cntt.dev.backend.common.security.EndpointRule;
import cntt.dev.backend.common.security.ISecurityRouteProvider;
import cntt.dev.backend.security.filter.BearerTokenAuthenticationFilter;
import cntt.dev.backend.security.filter.JsonAccessDeniedHandler;
import cntt.dev.backend.security.filter.JsonAuthenticationEntryPoint;
import cntt.dev.backend.security.token.AccessTokenClaims;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityConfigTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SecurityConfig securityConfig = new SecurityConfig();

    @Test
    void corsConfigurationSourceAppliesExplicitOriginsAndDefaults() {
        CorsProperties props = new CorsProperties(
                List.of(" http://localhost:3000 ", "http://localhost:5173"),
                List.of("GET", "POST"),
                List.of("Authorization", "Content-Type"),
                List.of("X-Trace-Id", "Retry-After"),
                true,
                Duration.ofHours(1)
        );

        CorsConfigurationSource source = securityConfig.corsConfigurationSource(props);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");
        CorsConfiguration cors = source.getCorsConfiguration(request);

        assertEquals(List.of("http://localhost:3000", "http://localhost:5173"), cors.getAllowedOrigins());
        assertNull(cors.getAllowedOriginPatterns());
        assertEquals(List.of("GET", "POST"), cors.getAllowedMethods());
        assertEquals(List.of("Authorization", "Content-Type"), cors.getAllowedHeaders());
        assertEquals(List.of("X-Trace-Id", "Retry-After"), cors.getExposedHeaders());
        assertEquals(Boolean.TRUE, cors.getAllowCredentials());
        assertEquals(3600L, cors.getMaxAge());
    }

    @Test
    void corsConfigurationSourceSwitchesToOriginPatternsWhenWildcardPresent() {
        CorsProperties props = new CorsProperties(
                List.of("https://*.instagramclone.local"),
                null,
                List.of("*"),
                null,
                true,
                null
        );

        CorsConfigurationSource source = securityConfig.corsConfigurationSource(props);
        CorsConfiguration cors = source.getCorsConfiguration(new MockHttpServletRequest("OPTIONS", "/api/v1/auth/login"));

        assertNull(cors.getAllowedOrigins());
        assertEquals(List.of("https://*.instagramclone.local"), cors.getAllowedOriginPatterns());
        assertEquals(3600L, cors.getMaxAge());
        assertEquals(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"), cors.getAllowedMethods());
    }

    @Test
    void jsonAuthenticationEntryPointReturns401ApiResponse() throws Exception {
        JsonAuthenticationEntryPoint entryPoint = new JsonAuthenticationEntryPoint(objectMapper);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");
        MockHttpServletResponse response = new MockHttpServletResponse();

        entryPoint.commence(request, response, new BadCredentialsException("missing token"));

        assertEquals(401, response.getStatus());
        assertTrue(response.getContentType().startsWith("application/json"));

        JsonNode body = objectMapper.readTree(response.getContentAsByteArray());
        assertFalse(body.get("success").asBoolean());
        assertEquals(CommonErrorCode.UNAUTHORIZED.getCode(), body.get("code").asString());
        assertEquals(CommonErrorCode.UNAUTHORIZED.getDefaultMessage(), body.get("message").asString());
    }

    @Test
    void jsonAccessDeniedHandlerReturns403ApiResponse() throws Exception {
        JsonAccessDeniedHandler handler = new JsonAccessDeniedHandler(objectMapper);
        MockHttpServletRequest request = new MockHttpServletRequest("PATCH", "/api/v1/admin/users/1/status");
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.handle(request, response, new AccessDeniedException("forbidden"));

        assertEquals(403, response.getStatus());
        assertTrue(response.getContentType().startsWith("application/json"));

        JsonNode body = objectMapper.readTree(response.getContentAsByteArray());
        assertFalse(body.get("success").asBoolean());
        assertEquals(CommonErrorCode.ACCESS_DENIED.getCode(), body.get("code").asString());
        assertEquals(CommonErrorCode.ACCESS_DENIED.getDefaultMessage(), body.get("message").asString());
    }

    @Test
    void routeProviderContractSupportsPublicAndRoleRules() {
        ISecurityRouteProvider provider = new ISecurityRouteProvider() {
            @Override
            public List<EndpointRule> publicEndpoints() {
                return List.of(EndpointRule.permitAll(HttpMethod.POST, "/api/v1/auth/login"));
            }

            @Override
            public List<EndpointRule> roleProtectedEndpoints() {
                return List.of(EndpointRule.requireAnyRole("/api/v1/admin/**", "ADMIN", "MODERATOR"));
            }
        };

        assertEquals(1, provider.publicEndpoints().size());
        assertEquals(1, provider.roleProtectedEndpoints().size());
        assertTrue(provider.publicEndpoints().getFirst().isPublic());
        assertFalse(provider.roleProtectedEndpoints().getFirst().isPublic());
    }

    @Test
    void bearerTokenFilterRegistrationIsDisabledForServletContainer() {
        BearerTokenAuthenticationFilter filter = new BearerTokenAuthenticationFilter(
                rawJwt -> new AccessTokenClaims("jti", "user-1", "session-1", "huy", java.util.Set.of("USER"), java.time.Instant.now(), java.time.Instant.now().plusSeconds(60)),
                new JsonAuthenticationEntryPoint(objectMapper)
        );

        FilterRegistrationBean<BearerTokenAuthenticationFilter> registration =
                securityConfig.bearerTokenAuthenticationFilterRegistration(filter);

        assertFalse(registration.isEnabled());
        assertEquals(filter, registration.getFilter());
    }
}
