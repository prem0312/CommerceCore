package com.commercecore.backend.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthRateLimitInterceptorTest {
    @Test
    void loginLimitReturns429AfterTenRequestsFromSameAddress() throws Exception {
        AuthRateLimitInterceptor limiter = new AuthRateLimitInterceptor(new ObjectMapper());
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.setRemoteAddr("192.0.2.44");

        for (int i = 0; i < 10; i++) {
            assertTrue(limiter.preHandle(request, new MockHttpServletResponse(), new Object()));
        }
        MockHttpServletResponse limited = new MockHttpServletResponse();
        assertEquals(false, limiter.preHandle(request, limited, new Object()));
        assertEquals(429, limited.getStatus());
        assertTrue(Long.parseLong(limited.getHeader("Retry-After")) > 0);
    }
}
