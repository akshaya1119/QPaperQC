package com.qpaperqc.backend.infrastructure.config;

import com.qpaperqc.backend.application.TenantApiKeyService;
import com.qpaperqc.backend.infrastructure.security.ApiKeyAuthenticationFilter;
import com.qpaperqc.backend.infrastructure.security.JwtAuthenticationFilter;
import com.qpaperqc.backend.infrastructure.security.RefusedRequestHandlers;
import com.qpaperqc.backend.infrastructure.security.JwtService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    // Tenant-scoped roles from the RBAC matrix (design spec §3) — excludes PLATFORM_SUPER_ADMIN,
    // which belongs to no tenant and must never satisfy a tenant-scoped authorization check.
    private static final String[] TENANT_ROLES = {"ADMINISTRATOR", "OPERATOR", "REVIEWER", "MANAGEMENT"};

    private final JwtService jwtService;
    private final TenantApiKeyService tenantApiKeyService;

    @Value("${app.cors.allowed-origins}")
    private List<String> allowedOrigins;

    public SecurityConfig(JwtService jwtService, TenantApiKeyService tenantApiKeyService) {
        this.jwtService = jwtService;
        this.tenantApiKeyService = tenantApiKeyService;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // /error must be permitAll: any unhandled exception that reaches
                        // response.sendError() triggers an internal server-side forward to this
                        // path, which re-enters this same filter chain — if it isn't permitted,
                        // that forward gets rejected as 403, silently replacing the real error
                        // status (400/500/etc.) with a misleading "Forbidden".
                        .requestMatchers("/actuator/health", "/error", "/api/v1/auth/login", "/api/v1/platform-auth/login",
                                "/api/v1/auth/forgot-password", "/api/v1/auth/reset-password/verify",
                                "/api/v1/auth/reset-password/confirm",
                                "/api/v1/auth/login/verify-otp", "/api/v1/auth/login/resend-otp").permitAll()
                        .requestMatchers("/api/v1/platform-auth/**", "/api/v1/platform/**").hasRole("PLATFORM_SUPER_ADMIN")
                        // Authenticated by ApiKeyAuthenticationFilter (a static per-tenant key in the
                        // X-API-Key header), not a JWT/role — that filter itself rejects with 401
                        // before the request ever reaches a controller if the key is missing/invalid.
                        .requestMatchers("/api/v1/integration/**").permitAll()
                        .requestMatchers("/api/v1/auth/**", "/api/v1/tenant/**").hasAnyRole(TENANT_ROLES)
                        .anyRequest().authenticated())
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(RefusedRequestHandlers.notSignedIn())
                        .accessDeniedHandler(RefusedRequestHandlers.notAllowed()))
                .addFilterBefore(new JwtAuthenticationFilter(jwtService), UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(new ApiKeyAuthenticationFilter(tenantApiKeyService), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    private CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(allowedOrigins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type"));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
