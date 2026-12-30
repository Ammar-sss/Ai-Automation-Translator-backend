package com.just.AiAutomationTranslater.translatorservice.security.ratelimit;

import com.just.AiAutomationTranslater.translatorservice.common.crypto.TokenHasher;
import com.just.AiAutomationTranslater.translatorservice.common.security.AuthUserId;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiPaths;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.just.AiAutomationTranslater.translatorservice.exceptions.RateLimitUnavailableException;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiErrorResponseFactory;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final String KEY_PREFIX = "translatorservice:ratelimit:";
    private static final int HEALTH_CHECKS_PER_MINUTE = 60;
    private final Cache<String, AtomicInteger> healthCheckCounts = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(Duration.ofMinutes(1))
            .build();

    private final ApiErrorResponseFactory errorResponses;
    private final RedisRateLimiter redisRateLimiter;
    private final int registerIpDaily;
    private final int dataReadPerUserMinute;
    private final int dataWritePerUserMinute;

    public RateLimitFilter(
            ApiErrorResponseFactory errorResponses,
            RedisRateLimiter redisRateLimiter,
            @Value("${app.quota.register-per-ip-daily:20}") int registerIpDaily,
            @Value("${app.quota.data-read-per-user-minute:120}") int dataReadPerUserMinute,
            @Value("${app.quota.data-write-per-user-minute:30}") int dataWritePerUserMinute) {
        this.errorResponses = errorResponses;
        this.redisRateLimiter = redisRateLimiter;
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
        if (path.equals(ApiPaths.ACTUATOR_HEALTH) || path.startsWith(ApiPaths.ACTUATOR_HEALTH + "/")) {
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
        errorResponses.write(response, HttpStatus.TOO_MANY_REQUESTS, messageCode, request.getLocale());
    }

    private void rejectUnavailable(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setHeader("Retry-After", "5");
        errorResponses.write(
                response, HttpStatus.SERVICE_UNAVAILABLE, "error.rate.limit.unavailable", request.getLocale());
    }

    private RateLimitSpec resolveLimit(HttpServletRequest request, String path) {
        if (path.equals(ApiPaths.Auth.PASSWORD_FORGOT)) {
            return new RateLimitSpec(
                    KEY_PREFIX + "hour:password-reset-request:" + getClientIpKey(request),
                    3, Duration.ofHours(1));
        }

        if (path.equals(ApiPaths.Auth.PASSWORD_RESET)) {
            return new RateLimitSpec(
                    KEY_PREFIX + "minute:password-reset-confirm:" + getClientIpKey(request),
                    10, Duration.ofMinutes(1));
        }

        if (ApiPaths.Auth.PUBLIC_POST_PATHS.contains(path)) {
            String key = KEY_PREFIX + "minute:auth:" + getClientIpKey(request) + ":" + path;
            return new RateLimitSpec(key, 10, Duration.ofMinutes(1));
        }

        if (path.equals(ApiPaths.TRANSLATE)) {
            boolean authenticated = isAuthenticatedRequest();
            return new RateLimitSpec(
                    KEY_PREFIX + "minute:translate:"
                            + (authenticated ? getRateLimitUserKey(request) : "ip:" + getClientIpKey(request)),
                    authenticated ? 20 : 5,
                    Duration.ofMinutes(1));
        }

        if (path.startsWith(ApiPaths.TTS + "/") || path.equals(ApiPaths.TTS)) {
            boolean authenticated = isAuthenticatedRequest();
            return new RateLimitSpec(
                    KEY_PREFIX + "minute:tts:"
                            + (authenticated ? getRateLimitUserKey(request) : "ip:" + getClientIpKey(request)),
                    authenticated ? 10 : 5,
                    Duration.ofMinutes(1));
        }

        if (path.equals(ApiPaths.Users.ME) && request.getMethod().equals("DELETE")) {
            return new RateLimitSpec(
                    KEY_PREFIX + "minute:account-delete:" + getRateLimitUserKey(request),
                    3, Duration.ofHours(1));
        }

        if (path.equals(ApiPaths.Users.ME_PASSWORD) && request.getMethod().equals("POST")) {
            return new RateLimitSpec(
                    KEY_PREFIX + "hour:password-change:" + getRateLimitUserKey(request),
                    3, Duration.ofHours(1));
        }

        if (path.equals(ApiPaths.Auth.SOCIAL_LINK) && request.getMethod().equals("POST")) {
            return new RateLimitSpec(
                    KEY_PREFIX + "minute:social-link:" + getRateLimitUserKey(request),
                    5, Duration.ofMinutes(1));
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
        return isRoute(path, ApiPaths.VOCABULARY)
                || isRoute(path, ApiPaths.Users.BASE)
                || isRoute(path, ApiPaths.ADMIN)
                || isRoute(path, ApiPaths.ROLES);
    }

    private boolean isRoute(String path, String prefix) {
        return path.equals(prefix) || path.startsWith(prefix + "/");
    }

    private String getRateLimitUserKey(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (isAuthenticatedRequest()) {
            assert auth != null;
            if (auth.getPrincipal() instanceof AuthUserId authUserId
                    && authUserId.getUserId() != null) {
                return "user:" + authUserId.getUserId();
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
        if (path.equals(ApiPaths.Auth.REGISTER)) {
            return redisRateLimiter.consumeDaily(
                    KEY_PREFIX + "daily:register:" + getClientIpKey(request),
                    registerIpDaily);
        }
        return null;
    }

    private record RateLimitSpec(String key, int capacity, Duration refillPeriod) {
    }
}
