package com.spendwise.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.spendwise.config.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Простий rate limiting (фіксоване вікно 60 с) за IP-адресою:
 * окремий суворіший ліміт для автентифікаційних маршрутів та загальний — для змінюючих запитів.
 * При перевищенні повертає 429 з Retry-After і retryAfterSeconds.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Set<String> AUTH_PATHS = Set.of(
            "/api/auth/login", "/api/auth/register", "/api/auth/forgot-password",
            "/api/auth/resend-verification", "/api/auth/reset-password");

    private final AppProperties props;
    private final ObjectMapper mapper;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public RateLimitFilter(AppProperties props, ObjectMapper mapper) {
        this.props = props;
        this.mapper = mapper;
    }

    private static final class Window {
        final long startedAt;
        final AtomicInteger count = new AtomicInteger();
        Window(long startedAt) { this.startedAt = startedAt; }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !props.rateLimit().enabled() || !request.getRequestURI().startsWith("/api/")
                || "GET".equals(request.getMethod()) || "OPTIONS".equals(request.getMethod())
                || "HEAD".equals(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String ip = clientIp(request);
        boolean auth = AUTH_PATHS.contains(request.getRequestURI());
        String bucket = (auth ? "auth:" : "write:") + ip;
        int limit = auth ? props.rateLimit().authPerMinute() : props.rateLimit().writePerMinute();

        long now = System.currentTimeMillis();
        Window w = windows.compute(bucket, (k, existing) ->
                existing == null || now - existing.startedAt >= 60_000 ? new Window(now) : existing);
        int current = w.count.incrementAndGet();
        if (current > limit) {
            int retryAfter = (int) Math.max(1, (60_000 - (now - w.startedAt)) / 1000);
            Problems.write(response, mapper, 429, "RATE_LIMIT_EXCEEDED", "Перевищено ліміт запитів",
                    "Забагато запитів. Спробуйте пізніше.", request.getRequestURI(), retryAfter);
            return;
        }
        chain.doFilter(request, response);
    }

    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    @Scheduled(fixedDelay = 120_000)
    public void cleanup() {
        long now = System.currentTimeMillis();
        windows.entrySet().removeIf(e -> now - e.getValue().startedAt > 120_000);
    }

    /** Для тестів. */
    public void reset() {
        windows.clear();
    }
}
