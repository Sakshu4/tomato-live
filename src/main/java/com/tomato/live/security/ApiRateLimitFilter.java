package com.tomato.live.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.web.ApiError;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
public class ApiRateLimitFilter extends OncePerRequestFilter {
    private static final long WINDOW_MILLIS = 60_000;
    private static final int MAXIMUM_BUCKETS = 10_000;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper;
    private final int requestsPerMinute;

    public ApiRateLimitFilter(ObjectMapper objectMapper,
                              @org.springframework.beans.factory.annotation.Value(
                                      "${app.rate-limit.requests-per-minute:600}") int requestsPerMinute) {
        this.objectMapper = objectMapper;
        this.requestsPerMinute = requestsPerMinute;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        long now = System.currentTimeMillis();
        long window = now / WINDOW_MILLIS;
        String key = identity(request) + ":" + routeGroup(request);
        AtomicBoolean allowed = new AtomicBoolean();
        windows.compute(key, (ignored, current) -> {
            if (current == null || current.number != window) {
                allowed.set(true);
                return new Window(window, 1);
            }
            if (current.count >= requestsPerMinute) {
                return current;
            }
            allowed.set(true);
            return new Window(window, current.count + 1);
        });
        if (!allowed.get()) {
            if (windows.size() > MAXIMUM_BUCKETS) {
                windows.entrySet().removeIf(entry -> entry.getValue().number < window);
            }
            response.setStatus(429);
            response.setContentType("application/json");
            response.setHeader("Retry-After", "60");
            objectMapper.writeValue(response.getOutputStream(), new ApiError(
                    Instant.now().toString(), 429, "RATE_LIMITED",
                    "Too many requests; retry after the current rate-limit window",
                    request.getRequestURI()));
            return;
        }
        filterChain.doFilter(request, response);
    }

    private String identity(HttpServletRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
            return "actor:" + jwt.getSubject();
        }
        return "ip:" + request.getRemoteAddr();
    }

    private String routeGroup(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path.equals("/api/orders")) {
            return request.getMethod() + ":orders";
        }
        if (path.matches("/api/orders/[^/]+/status")) {
            return request.getMethod() + ":order-status";
        }
        if (path.matches("/api/riders/[^/]+/location")) {
            return request.getMethod() + ":rider-location";
        }
        return request.getMethod() + ":" + path.replaceAll("/[0-9a-fA-F-]{36}(?=/|$)", "/{id}");
    }

    private record Window(long number, int count) {
    }
}
