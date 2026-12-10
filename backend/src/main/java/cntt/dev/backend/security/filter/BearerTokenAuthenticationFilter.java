package cntt.dev.backend.security.filter;

import cntt.dev.backend.common.security.AuthenticatedPrincipal;
import cntt.dev.backend.security.token.AccessTokenClaims;
import cntt.dev.backend.security.token.IAccessTokenVerifier;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Objects;

/**
 * Extracts and verifies JWT Bearer tokens, populating {@link SecurityContextHolder} on success
 * or delegating invalid token failures to {@link AuthenticationEntryPoint}.
 */
@Component
public class BearerTokenAuthenticationFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(BearerTokenAuthenticationFilter.class);
    private static final String BEARER_SCHEME = "Bearer";
    private static final String BEARER_PREFIX = "Bearer ";
    private static final String ROLE_PREFIX = "ROLE_";

    private final IAccessTokenVerifier accessTokenVerifier;
    private final AuthenticationEntryPoint authenticationEntryPoint;
    private final WebAuthenticationDetailsSource authenticationDetailsSource = new WebAuthenticationDetailsSource();

    public BearerTokenAuthenticationFilter(
            IAccessTokenVerifier accessTokenVerifier,
            AuthenticationEntryPoint authenticationEntryPoint
    ) {
        this.accessTokenVerifier = Objects.requireNonNull(accessTokenVerifier, "accessTokenVerifier must not be null");
        this.authenticationEntryPoint = Objects.requireNonNull(
                authenticationEntryPoint,
                "authenticationEntryPoint must not be null"
        );
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (isAlreadyAuthenticated()) {
            filterChain.doFilter(request, response);
            return;
        }

        String authorizationHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        String trimmedHeader = authorizationHeader == null ? null : authorizationHeader.trim();
        if (trimmedHeader == null || !isBearerScheme(trimmedHeader)) {
            filterChain.doFilter(request, response);
            return;
        }

        String rawToken = trimmedHeader.length() > BEARER_PREFIX.length()
                ? trimmedHeader.substring(BEARER_PREFIX.length()).trim()
                : "";
        if (rawToken.isEmpty()) {
            handleAuthenticationFailure(request, response, new BadCredentialsException("Missing bearer token"));
            return;
        }

        try {
            AccessTokenClaims claims = accessTokenVerifier.verifyAndParse(rawToken);
            if (claims == null) {
                throw new BadCredentialsException("Access token claims must not be null");
            }
            // shortcut: revocation check omitted until IAccessTokenRevocationStore is implemented
            AuthenticatedPrincipal principal = toPrincipal(claims);
            List<SimpleGrantedAuthority> authorities = principal.roles().stream()
                    .map(role -> new SimpleGrantedAuthority(ROLE_PREFIX + role))
                    .toList();

            UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                    principal,
                    null,
                    authorities
            );
            authentication.setDetails(authenticationDetailsSource.buildDetails(request));

            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
        } catch (JwtException | IllegalArgumentException | AuthenticationException ex) {
            handleAuthenticationFailure(request, response, ex);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private static boolean isAlreadyAuthenticated() {
        Authentication existing = SecurityContextHolder.getContext().getAuthentication();
        return existing != null && existing.isAuthenticated() && !(existing instanceof AnonymousAuthenticationToken);
    }

    private static boolean isBearerScheme(String trimmedHeader) {
        return trimmedHeader.equalsIgnoreCase(BEARER_SCHEME)
                || trimmedHeader.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length());
    }

    private static AuthenticatedPrincipal toPrincipal(AccessTokenClaims claims) {
        if (claims.userId() == null || claims.sessionId() == null || claims.username() == null) {
            throw new BadCredentialsException("Access token is missing required claims");
        }
        return new AuthenticatedPrincipal(
                claims.userId(),
                claims.sessionId(),
                claims.username(),
                claims.roles()
        );
    }

    private void handleAuthenticationFailure(
            HttpServletRequest request,
            HttpServletResponse response,
            Exception ex
    ) throws ServletException, IOException {
        SecurityContextHolder.clearContext();
        log.debug(
                "Bearer token authentication failed for {} {}: {}",
                request.getMethod(),
                request.getRequestURI(),
                ex.getClass().getSimpleName()
        );
        AuthenticationException authException = ex instanceof AuthenticationException existing
                ? existing
                : new BadCredentialsException("Invalid or expired access token", ex);
        authenticationEntryPoint.commence(request, response, authException);
    }
}
