package cntt.dev.backend.security.config;

import cntt.dev.backend.common.security.EndpointRule;
import cntt.dev.backend.common.security.ISecurityRouteProvider;
import cntt.dev.backend.security.filter.BearerTokenAuthenticationFilter;
import cntt.dev.backend.security.filter.JsonAccessDeniedHandler;
import cntt.dev.backend.security.filter.JsonAuthenticationEntryPoint;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties({CorsProperties.class, JwtProperties.class})
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            CorsConfigurationSource corsConfigurationSource,
            List<ISecurityRouteProvider> routeProviders,
            BearerTokenAuthenticationFilter bearerTokenAuthenticationFilter,
            JsonAuthenticationEntryPoint authenticationEntryPoint,
            JsonAccessDeniedHandler accessDeniedHandler
    ) throws Exception {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> headers
                        .frameOptions(HeadersConfigurer.FrameOptionsConfig::deny)
                        .referrerPolicy(referrer -> referrer
                                .policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN)))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(HttpMethod.OPTIONS, "/**").permitAll();
                    auth.requestMatchers("/error", "/actuator/health", "/actuator/health/**").permitAll();
                    registerModuleRoutes(auth, routeProviders);
                    auth.anyRequest().authenticated();
                });

        http.addFilterBefore(bearerTokenAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    // Prevent Spring Boot from also registering the @Component filter outside SecurityFilterChain
    @Bean
    public FilterRegistrationBean<BearerTokenAuthenticationFilter> bearerTokenAuthenticationFilterRegistration(
            BearerTokenAuthenticationFilter filter
    ) {
        FilterRegistrationBean<BearerTokenAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(CorsProperties corsProperties) {
        CorsConfiguration config = new CorsConfiguration();

        boolean hasWildcardOrigin = corsProperties.allowedOrigins().stream()
                .anyMatch(origin -> origin.contains("*"));
        if (hasWildcardOrigin) {
            config.setAllowedOriginPatterns(corsProperties.allowedOrigins());
        } else {
            config.setAllowedOrigins(corsProperties.allowedOrigins());
        }

        config.setAllowedMethods(corsProperties.allowedMethods());
        config.setAllowedHeaders(corsProperties.allowedHeaders());
        config.setExposedHeaders(corsProperties.exposedHeaders());
        config.setAllowCredentials(corsProperties.allowCredentials());
        config.setMaxAge(corsProperties.maxAge().toSeconds());

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    private static void registerModuleRoutes(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry auth,
            List<ISecurityRouteProvider> routeProviders
    ) {
        if (routeProviders == null) {
            return;
        }
        for (ISecurityRouteProvider provider : routeProviders) {
            for (EndpointRule rule : provider.publicEndpoints()) {
                if (rule.method() != null) {
                    auth.requestMatchers(rule.method(), rule.pattern()).permitAll();
                } else {
                    auth.requestMatchers(rule.pattern()).permitAll();
                }
            }
            for (EndpointRule rule : provider.roleProtectedEndpoints()) {
                if (rule.isPublic()) {
                    continue;
                }
                String[] roles = rule.requiredRoles().toArray(String[]::new);
                if (rule.method() != null) {
                    auth.requestMatchers(rule.method(), rule.pattern()).hasAnyRole(roles);
                } else {
                    auth.requestMatchers(rule.pattern()).hasAnyRole(roles);
                }
            }
        }
    }
}
