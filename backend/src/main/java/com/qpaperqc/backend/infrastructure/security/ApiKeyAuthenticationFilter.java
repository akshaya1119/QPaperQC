package com.qpaperqc.backend.infrastructure.security;

import com.qpaperqc.backend.application.TenantApiKeyService;
import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Authenticates the external manuscript-receiving integration path (/api/v1/integration/**) via a
 * per-tenant API key sent in the {@code X-API-Key} header — parallel to {@link JwtAuthenticationFilter}
 * but for machine-to-machine calls that have no user session/JWT at all. A valid key resolves
 * straight to a tenant, same as a JWT's tenant_id claim does today.
 */
public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    private static final String HEADER_NAME = "X-API-Key";

    private final TenantApiKeyService tenantApiKeyService;

    public ApiKeyAuthenticationFilter(TenantApiKeyService tenantApiKeyService) {
        this.tenantApiKeyService = tenantApiKeyService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (!request.getRequestURI().startsWith("/api/v1/integration/")) {
            filterChain.doFilter(request, response);
            return;
        }

        String key = request.getHeader(HEADER_NAME);
        Optional<UUID> tenantId = tenantApiKeyService.resolveTenantId(key);

        if (tenantId.isEmpty()) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json");
            response.getWriter().write("{\"error\":\"Missing or invalid API key\"}");
            return;
        }

        try {
            TenantContext.set(tenantId.get());
            var authentication = new UsernamePasswordAuthenticationToken(
                    "api-integration", null, List.of(new SimpleGrantedAuthority("ROLE_INTEGRATION")));
            SecurityContextHolder.getContext().setAuthentication(authentication);
            filterChain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }
}
