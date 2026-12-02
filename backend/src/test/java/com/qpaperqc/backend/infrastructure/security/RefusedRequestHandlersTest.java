package com.qpaperqc.backend.infrastructure.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;

import static org.assertj.core.api.Assertions.assertThat;

class RefusedRequestHandlersTest {

    @Test
    void anExpiredLoginGets401AndASignInAgainMessage() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/tenant/paper-qc/PM-1/questions");
        request.setAttribute(RefusedRequestHandlers.REFUSAL_REASON, "login of 'kartikey3' expired at 2026-10-29T06:10:55Z");
        MockHttpServletResponse response = new MockHttpServletResponse();

        RefusedRequestHandlers.notSignedIn().commence(request, response, new InsufficientAuthenticationException("x"));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("please sign in again");
    }

    @Test
    void aRoleThatIsNotAllowedGets403AndAPermissionMessage() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        RefusedRequestHandlers.notAllowed().handle(new MockHttpServletRequest("PUT", "/api/v1/tenant/jumbling-master"),
                response, new AccessDeniedException("x"));

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString()).isEqualTo("{\"error\":\"You don't have permission to do this.\"}");
    }
}
