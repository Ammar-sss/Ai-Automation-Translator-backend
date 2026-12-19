package com.just.AiAutomationTranslater.translatorservice.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.just.AiAutomationTranslater.translatorservice.authuser.security.AuthUser;
import com.just.AiAutomationTranslater.translatorservice.res.Response;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);
    private static final String KEY_PREFIX = "translatorservice:ratelimit:";
    private static final int HEALTH_CHECKS_PER_MINUTE = 60;
    private final Cache<String, AtomicInteger> healthCheckCounts = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(Duration.ofMinutes(1))
            .build();

    private final ObjectMapper objectMapper;
    private final RedisRateLimiter redisRateLimiter;
    private final MessageSource messageSource;
    private final int registerIpDaily;
    private final int dataReadPerUserMinute;
    private final int dataWritePerUserMinute;

    public RateLimitFilter(
            ObjectMapper objectMapper,
            RedisRateLimiter redisRateLimiter,
            MessageSource messageSource,
            @Value("${app.quota.register-per-ip-daily:20}") int registerIpDaily,
            @Value("${app.quota.data-read-per-user-minute:120}") int dataReadPerUserMinute,
            @Value("${app.quota.data-write-per-user-minute:30}") int dataWritePerUserMinute) {
        this.objectMapper = objectMapper;
        this.redisRateLimiter = redisRateLimiter;
        this.messageSource = messageSource;
        this.registerIpDaily = registerIpDaily;
        this.dataReadPerUserMinute = dataReadPerUserMinute;
        this.dataWritePerUserMinute = dataWritePerUserMinute;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain) throws ServletException, IOException {

        String path = request.getServletPath();
        if (path.equals("/actuator/health") || path.startsWith("/actuator/health/")) {
            int count = healthCheckCounts.get(getClientIpKey(request), _ -> new AtomicInteger())
                    .incrementAndGet();
            if (count > HEALTH_CHECKS_PER_MINUTE) {
                reject(request, response, new RedisRateLimiter.Consumption(false, 0, 60_000),
                        "error.rate.limit.health.exceeded");
                return;
            }
            filterChain.doFilter(request, response);
            return;
        }

        RateLimitSpec limit = resolveLimit(request, path);
        if (limit == null) {
            filterChain.doFilter(request, response);
            return;
        }

        RedisRateLimiter.Consumption shortWindow;
        RedisRateLimiter.Consumption daily;
        try {
            shortWindow = redisRateLimiter.consumeToken(limit.key(), limit.capacity(), limit.refillPeriod());
            if (!shortWindow.allowed()) {
                reject(request, response, shortWindow, "error.rate.limit.exceeded");
                return;
            }

            daily = consumeDaily(request, path);
        } catch (RateLimitUnavailableException e) {
            log.error("Shared rate limiter unavailable; rejecting request", e);
            rejectUnavailable(request, response);
            return;
        }

        if (daily != null && !daily.allowed()) {
            reject(request, response, daily, "error.rate.limit.daily.exceeded");
            return;
        }

        response.setHeader("X-Rate-Limit-Remaining", Long.toString(shortWindow.remaining()));
        filterChain.doFilter(request, response);
    }

    private void reject(
            HttpServletRequest request,
            HttpServletResponse response,
            RedisRateLimiter.Consumption consumption,
            String messageCode) throws IOException {
        long waitSeconds = Math.max(1, (consumption.retryAfterMillis() + 999) / 1_000);
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", Long.toString(waitSeconds));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), Response.message(429,
                messageSource.getMessage(messageCode, null, request.getLocale())));
    }

    private void rejectUnavailable(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
        response.setHeader("Retry-After", "5");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(
                response.getWriter(),
                Response.message(503, messageSource.getMessage(
                        "error.rate.limit.unavailable", null, request.getLocale())));
    }

    private RateLimitSpec resolveLimit(HttpServletRequest request, String path) {
        if (path.equals("/api/v1/auth/login")
                || path.equals("/api/v1/auth/register")
                || path.equals("/api/v1/auth/refresh")
                || path.equals("/api/v1/auth/logout")
                || path.equals("/api/v1/auth/verify-email")
                || path.equals("/api/v1/auth/resend-verification")) {
            String key = KEY_PREFIX + "minute:auth:" + getClientIpKey(request) + ":" + path;
            return new RateLimitSpec(key, 10, Duration.ofMinutes(1));
        }

        if (path.equals("/api/v1/translate")) {
            boolean authenticated = isAuthenticatedRequest();
            return new RateLimitSpec(
                    KEY_PREFIX + "minute:translate:"
                            + (authenticated ? getRateLimitUserKey(request) : "ip:" + getClientIpKey(request)),
                    authenticated ? 20 : 5,
                    Duration.ofMinutes(1));
        }

        if (path.startsWith("/api/v1/tts/") || path.equals("/api/v1/tts")) {
            boolean authenticated = isAuthenticatedRequest();
            return new RateLimitSpec(
                    KEY_PREFIX + "minute:tts:"
                            + (authenticated ? getRateLimitUserKey(request) : "ip:" + getClientIpKey(request)),
                    authenticated ? 10 : 5,
                    Duration.ofMinutes(1));
        }

        if (isDataRoute(path)) {
            boolean read = request.getMethod().equals("GET") || request.getMethod().equals("HEAD");
            return new RateLimitSpec(
                    KEY_PREFIX + "minute:data:" + (read ? "read:" : "write:")
                            + getRateLimitUserKey(request),
                    read ? dataReadPerUserMinute : dataWritePerUserMinute,
                    Duration.ofMinutes(1));
        }

        return null;
    }

    private boolean isDataRoute(String path) {
        return isRoute(path, "/api/v1/vocabulary")
                || isRoute(path, "/api/v1/users")
                || isRoute(path, "/api/v1/admin")
                || isRoute(path, "/api/v1/roles");
    }

    private boolean isRoute(String path, String prefix) {
        return path.equals(prefix) || path.startsWith(prefix + "/");
    }

    private String getRateLimitUserKey(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (isAuthenticatedRequest()) {
            if (auth.getPrincipal() instanceof AuthUser authUser
                    && authUser.getUser().getId() != null) {
                return "user:" + authUser.getUser().getId();
            }
            if (auth.getName() != null) {
                return "user:" + TokenHasher.sha256(auth.getName());
            }
        }
        return "ip:" + getClientIpKey(request);
    }

    private boolean isAuthenticatedRequest() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.isAuthenticated()
                && !(auth instanceof AnonymousAuthenticationToken);
    }

    private String getClientIpKey(HttpServletRequest request) {
        return TokenHasher.sha256(request.getRemoteAddr());
    }

    private RedisRateLimiter.Consumption consumeDaily(HttpServletRequest request, String path) {
        if (path.equals("/api/v1/auth/register")) {
            return redisRateLimiter.consumeDaily(
                    KEY_PREFIX + "daily:register:" + getClientIpKey(request),
                    registerIpDaily);
        }
        return null;
    }

    private record RateLimitSpec(String key, int capacity, Duration refillPeriod) {
    }
}
