package com.qpaperqc.backend.infrastructure.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;

/**
 * What a refused request gets back, and what the server log records about it. Without these a
 * refusal was a bare "Forbidden" for every reason — an expired login looked the same as a role the
 * screen doesn't allow, and nothing was logged, so a refused save couldn't be explained afterwards.
 * <ul>
 *   <li>No valid login (missing, expired, not readable): 401 with "please sign in again" — the
 *       screens sign the user out with that message.</li>
 *   <li>Signed in, but the role isn't allowed: 403 with "you don't have permission".</li>
 * </ul>
 * Each is logged with the account (when known), the request and the reason — never the token.
 */
public final class RefusedRequestHandlers {

    /** Request attribute where {@link JwtAuthenticationFilter} notes why a token was rejected. */
    public static final String REFUSAL_REASON = "qpaperqc.refusalReason";

    private static final Logger log = LoggerFactory.getLogger(RefusedRequestHandlers.class);

    private RefusedRequestHandlers() {
    }

    public static AuthenticationEntryPoint notSignedIn() {
        return (request, response, exception) -> {
            Object reason = request.getAttribute(REFUSAL_REASON);
            log.warn("Request refused (not signed in): {} {} from {} — {}", request.getMethod(), request.getRequestURI(),
                    request.getRemoteAddr(), reason != null ? reason : "no login token sent");
            write(response, HttpServletResponse.SC_UNAUTHORIZED,
                    "Your login has expired or is not valid — please sign in again.");
        };
    }

    public static AccessDeniedHandler notAllowed() {
        return (request, response, exception) -> {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            log.warn("Request refused (role not allowed): {} {} by '{}' {} from {}", request.getMethod(),
                    request.getRequestURI(), auth != null ? auth.getName() : "?", auth != null ? auth.getAuthorities() : "",
                    request.getRemoteAddr());
            write(response, HttpServletResponse.SC_FORBIDDEN, "You don't have permission to do this.");
        };
    }

    private static void write(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"error\":\"" + message.replace("\"", "\\\"") + "\"}");
    }
}
