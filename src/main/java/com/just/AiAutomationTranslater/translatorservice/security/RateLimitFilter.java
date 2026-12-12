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
    private final int registerIpDaily;
    private final int translateUserDaily;
    private final int ttsUserDaily;
    private final int translateGlobalDaily;
    private final int ttsGlobalDaily;

    public RateLimitFilter(
            ObjectMapper objectMapper,
            RedisRateLimiter redisRateLimiter,
            @Value("${app.quota.translate-per-user-daily:300}") int translateUserDaily,
            @Value("${app.quota.tts-per-user-daily:100}") int ttsUserDaily,
            @Value("${app.quota.translate-global-daily:5000}") int translateGlobalDaily,
            @Value("${app.quota.tts-global-daily:2000}") int ttsGlobalDaily,
            @Value("${app.quota.register-per-ip-daily:20}") int registerIpDaily) {
        this.objectMapper = objectMapper;
        this.redisRateLimiter = redisRateLimiter;
        this.translateUserDaily = translateUserDaily;
        this.ttsUserDaily = ttsUserDaily;
        this.translateGlobalDaily = translateGlobalDaily;
        this.ttsGlobalDaily = ttsGlobalDaily;
        this.registerIpDaily = registerIpDaily;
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
                reject(response, new RedisRateLimiter.Consumption(false, 0, 60_000),
                        "Too many health checks. Please try again later.");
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
                reject(response, shortWindow, "Too many requests. Please try again later.");
                return;
            }

            daily = consumeDaily(request, path);
        } catch (RateLimitUnavailableException e) {
            log.error("Shared rate limiter unavailable; rejecting request", e);
            rejectUnavailable(response);
            return;
        }

        if (daily != null && !daily.allowed()) {
            reject(response, daily, "Daily limit reached. Please try again tomorrow.");
            return;
        }

        response.setHeader("X-Rate-Limit-Remaining", Long.toString(shortWindow.remaining()));
        filterChain.doFilter(request, response);
    }

    private void reject(
            HttpServletResponse response,
            RedisRateLimiter.Consumption consumption,
            String message) throws IOException {
        long waitSeconds = Math.max(1, (consumption.retryAfterMillis() + 999) / 1_000);
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", Long.toString(waitSeconds));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), Response.message(429, message));
    }

    private void rejectUnavailable(HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
        response.setHeader("Retry-After", "5");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(
                response.getWriter(),
                Response.message(503, "Request protection is temporarily unavailable."));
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
            return new RateLimitSpec(
                    KEY_PREFIX + "minute:translate:" + getRateLimitUserKey(request),
                    20,
                    Duration.ofMinutes(1));
        }

        if (path.startsWith("/api/v1/tts/") || path.equals("/api/v1/tts")) {
            return new RateLimitSpec(
                    KEY_PREFIX + "minute:tts:" + getRateLimitUserKey(request),
                    10,
                    Duration.ofMinutes(1));
        }

        return null;
    }

    private String getRateLimitUserKey(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated()
                && !(auth instanceof AnonymousAuthenticationToken)) {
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

    private String getClientIpKey(HttpServletRequest request) {
        return TokenHasher.sha256(request.getRemoteAddr());
    }

    private RedisRateLimiter.Consumption consumeDaily(HttpServletRequest request, String path) {
        if (path.equals("/api/v1/auth/register")) {
            return redisRateLimiter.consumeDaily(
                    KEY_PREFIX + "daily:register:" + getClientIpKey(request),
                    registerIpDaily);
        }

        boolean translate = path.equals("/api/v1/translate");
        boolean tts = path.equals("/api/v1/tts") || path.startsWith("/api/v1/tts/");
        if (!translate && !tts) {
            return null;
        }

        String userKey = getRateLimitUserKey(request);
        RedisRateLimiter.Consumption userLimit = translate
                ? redisRateLimiter.consumeDaily(
                        KEY_PREFIX + "daily:translate:user:" + userKey,
                        translateUserDaily)
                : redisRateLimiter.consumeDaily(
                        KEY_PREFIX + "daily:tts:user:" + userKey,
                        ttsUserDaily);
        if (!userLimit.allowed()) {
            return userLimit;
        }

        return translate
                ? redisRateLimiter.consumeDaily(
                        KEY_PREFIX + "daily:translate:global",
                        translateGlobalDaily)
                : redisRateLimiter.consumeDaily(
                        KEY_PREFIX + "daily:tts:global",
                        ttsGlobalDaily);
    }

    private record RateLimitSpec(String key, int capacity, Duration refillPeriod) {
    }
}
