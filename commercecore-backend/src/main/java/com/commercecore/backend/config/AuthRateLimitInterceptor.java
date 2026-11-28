package com.commercecore.backend.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** A bounded, per-process fixed-window limiter for public authentication endpoints. */
@Component
@RequiredArgsConstructor
public class AuthRateLimitInterceptor implements HandlerInterceptor {
    private static final int MAX_KEYS = 10_000;
    private static final Map<String, Limit> LIMITS = Map.of(
            "/auth/login", new Limit(10, Duration.ofMinutes(1)),
            "/auth/register", new Limit(5, Duration.ofHours(1)),
            "/auth/forgot-password", new Limit(5, Duration.ofHours(1)),
            "/auth/reset-password", new Limit(10, Duration.ofHours(1)),
            "/auth/verify-email", new Limit(20, Duration.ofHours(1)),
            "/auth/refresh-token", new Limit(30, Duration.ofMinutes(1)),
            "/auth/change-password", new Limit(5, Duration.ofHours(1))
    );

    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        if (!"POST".equalsIgnoreCase(request.getMethod())) return true;
        String uri = request.getRequestURI();
        String endpoint = LIMITS.keySet().stream().filter(uri::endsWith).findFirst().orElse(null);
        if (endpoint == null) return true;

        Limit limit = LIMITS.get(endpoint);
        long now = System.currentTimeMillis();
        String key = endpoint + "|" + request.getRemoteAddr();
        Window window = windowFor(key, now, limit.window);
        if (window == null) {
            writeLimitedResponse(request, response, now + Duration.ofMinutes(1).toMillis());
            return false;
        }

        synchronized (window) {
            if (window.count >= limit.requests) {
                writeLimitedResponse(request, response, window.endsAt);
                return false;
            }
            window.count++;
        }
        return true;
    }

    private Window windowFor(String key, long now, Duration duration) {
        synchronized (windows) {
            windows.entrySet().removeIf(entry -> entry.getValue().endsAt <= now);
            if (!windows.containsKey(key) && windows.size() >= MAX_KEYS) return null;
            return windows.compute(key, (ignored, current) -> current == null || current.endsAt <= now
                    ? new Window(now + duration.toMillis()) : current);
        }
    }

    private void writeLimitedResponse(HttpServletRequest request, HttpServletResponse response, long endsAt)
            throws IOException {
        long retrySeconds = Math.max(1, (endsAt - System.currentTimeMillis() + 999) / 1000);
        response.setStatus(429);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader("Retry-After", Long.toString(retrySeconds));
        objectMapper.writeValue(response.getOutputStream(), Map.of(
                "timestamp", LocalDateTime.now().toString(), "status", 429,
                "error", "Too Many Requests", "message", "Too many attempts. Please try again later.",
                "path", request.getRequestURI()));
    }

    private record Limit(int requests, Duration window) { }
    private static final class Window {
        private final long endsAt;
        private int count;
        private Window(long endsAt) { this.endsAt = endsAt; }
    }
}
