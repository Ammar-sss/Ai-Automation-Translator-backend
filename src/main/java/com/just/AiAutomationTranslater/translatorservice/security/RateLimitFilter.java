package com.just.AiAutomationTranslater.translatorservice.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.just.AiAutomationTranslater.translatorservice.res.Response;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private final ObjectMapper objectMapper;

    // Separate Caffeine caches per tier (expireAfterAccess cleans up idle buckets after 2x window)
    private final Cache<String, Bucket> authCache = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(2))
            .maximumSize(10_000)
            .build();

    private final Cache<String, Bucket> translateCache = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(2))
            .maximumSize(10_000)
            .build();

    private final Cache<String, Bucket> ttsCache = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(2))
            .maximumSize(10_000)
            .build();



    public RateLimitFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {

        String path = request.getRequestURI();
        Bucket bucket = resolveBucket(request, path);

        // If the endpoint isn't one of the rate-limited routes, continue normally
        if (bucket == null) {
            filterChain.doFilter(request, response);
            return;
        }

        // tryConsumeAndReturnRemaining gives us exact nanoseconds until next token refill
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);

        if (probe.isConsumed()) {
            response.setHeader("X-Rate-Limit-Remaining", String.valueOf(probe.getRemainingTokens()));
            filterChain.doFilter(request, response);
        } else {
            long waitForRefillSeconds = Math.max(1, TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()));

            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", String.valueOf(waitForRefillSeconds));
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);

            // Matches your AuthFilter JSON response pattern
            objectMapper.writeValue(
                    response.getWriter(),
                    Response.message(429, "Too many requests. Please try again later.")
            );
        }
    }

    private Bucket resolveBucket(HttpServletRequest request, String path) {
        // 1. Public auth endpoints: one bucket per IP *per endpoint*
        if (path.equals("/api/v1/auth/login")
                || path.equals("/api/v1/auth/register")
                || path.equals("/api/v1/auth/refresh")
                || path.equals("/api/v1/auth/verify-email")
                || path.equals("/api/v1/auth/resend-verification")) {
            String key = "auth:" + getClientIp(request) + ":" + path;
            return authCache.get(key, _ -> createBucket(10, Duration.ofMinutes(1)));
        }

// 2. Translate: per user
        if (path.equals("/api/v1/translate")) {
            String key = getRateLimitUserKey(request);
            return translateCache.get(key, _ -> createBucket(20, Duration.ofMinutes(1)));
        }

// 3. TTS: per user
        if (path.startsWith("/api/v1/tts/") || path.equals("/api/v1/tts")) {
            String key = getRateLimitUserKey(request);
            return ttsCache.get(key, _ -> createBucket(10, Duration.ofMinutes(1)));
        }

        return null;
    }

    private Bucket createBucket(int capacity, Duration refillDuration) {
        Bandwidth limit = Bandwidth.builder()
                .capacity(capacity)
                .refillGreedy(capacity, refillDuration)
                .build();
        return Bucket.builder()
                .addLimit(limit)
                .build();
    }

    private String getRateLimitUserKey(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated()
                && !(auth instanceof AnonymousAuthenticationToken)
                && auth.getName() != null) {
            return "user:" + auth.getName();
        }
        return "ip:" + getClientIp(request);
    }

    private String getClientIp(HttpServletRequest request) {
        return request.getRemoteAddr();
    }
}