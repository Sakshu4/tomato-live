package com.tomato.live.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.web.ApiError;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiRateLimitFilterTest {
    @Test
    void rejectsRequestsAfterTheConfiguredWindowLimit() throws Exception {
        ApiRateLimitFilter filter = new ApiRateLimitFilter(new ObjectMapper(), 1);
        AtomicInteger passed = new AtomicInteger();
        var chain = (jakarta.servlet.FilterChain) (request, response) -> passed.incrementAndGet();

        MockHttpServletResponse first = invoke(filter, chain);
        MockHttpServletResponse second = invoke(filter, chain);

        assertEquals(200, first.getStatus());
        assertEquals(429, second.getStatus());
        assertEquals(1, passed.get());
        assertTrue(second.getContentAsString().contains("\"error\":\"RATE_LIMITED\""));
    }

    private MockHttpServletResponse invoke(ApiRateLimitFilter filter, jakarta.servlet.FilterChain chain)
            throws IOException, jakarta.servlet.ServletException {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test");
        request.setRemoteAddr("127.0.0.1");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }
}
