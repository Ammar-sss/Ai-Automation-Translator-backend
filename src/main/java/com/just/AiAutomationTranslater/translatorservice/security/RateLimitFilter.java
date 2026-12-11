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

    private final Cache<String, Bucket> translateDailyCache = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofHours(25))
            .maximumSize(10_000)
            .build();

    private final Cache<String, Bucket> ttsDailyCache = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofHours(25))
            .maximumSize(10_000)
            .build();

    private final Cache<String, Bucket> registerDailyCache = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofHours(25))
            .maximumSize(10_000)
            .build();

    private final int registerIpDaily;
    private final int translateUserDaily;
    private final int ttsUserDaily;
    private final Bucket translateGlobalDaily;
    private final Bucket ttsGlobalDaily;


    public RateLimitFilter(ObjectMapper objectMapper,
                           @Value("${app.quota.translate-per-user-daily:300}") int translateUserDaily,
                           @Value("${app.quota.tts-per-user-daily:100}") int ttsUserDaily,
                           @Value("${app.quota.translate-global-daily:5000}") int translateGlobalDaily,
                           @Value("${app.quota.tts-global-daily:2000}") int ttsGlobalDaily,
                           @Value("${app.quota.register-per-ip-daily:20}") int registerIpDaily) {
        this.registerIpDaily = registerIpDaily;
        this.objectMapper = objectMapper;
        this.translateUserDaily = translateUserDaily;
        this.ttsUserDaily = ttsUserDaily;
        this.translateGlobalDaily = createDailyBucket(translateGlobalDaily);
        this.ttsGlobalDaily = createDailyBucket(ttsGlobalDaily);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {

        String path = request.getServletPath(); // decoded, same as AuthFilter
        Bucket bucket = resolveBucket(request, path);

        if (bucket == null) {
            filterChain.doFilter(request, response);
            return;
        }

        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        if (!probe.isConsumed()) {
            reject(response, probe, "Too many requests. Please try again later.");
            return;
        }

        ConsumptionProbe daily = consumeDaily(request, path);
        if (daily != null && !daily.isConsumed()) {
            reject(response, daily, "Daily limit reached. Please try again tomorrow.");
            return;
        }

        response.setHeader("X-Rate-Limit-Remaining", String.valueOf(probe.getRemainingTokens()));
        filterChain.doFilter(request, response);
    }

    private void reject(HttpServletResponse response, ConsumptionProbe probe, String message) throws IOException {
        long waitSeconds = Math.max(1, TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()));
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", String.valueOf(waitSeconds));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), Response.message(429, message));
    }

    private Bucket resolveBucket(HttpServletRequest request, String path) {
        // 1. Public auth endpoints: one bucket per IP *per endpoint*
        if (path.equals("/api/v1/auth/login")
                || path.equals("/api/v1/auth/register")
                || path.equals("/api/v1/auth/refresh")
                || path.equals("/api/v1/auth/logout")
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

    // Returns null if the path has no daily quota. Per-user is checked first, so a
    // blocked user does not use up the global budget.
    private ConsumptionProbe consumeDaily(HttpServletRequest request, String path) {
        if (path.equals("/api/v1/auth/register")) {
            return registerDailyCache
                    .get(getClientIp(request), _ -> createDailyBucket(registerIpDaily))
                    .tryConsumeAndReturnRemaining(1);
        }
        boolean translate = path.equals("/api/v1/translate");
        boolean tts = path.equals("/api/v1/tts") || path.startsWith("/api/v1/tts/");
        if (!translate && !tts) {
            return null;
        }

        String user = getRateLimitUserKey(request);
        Bucket perUser = translate
                ? translateDailyCache.get(user, _ -> createDailyBucket(translateUserDaily))
                : ttsDailyCache.get(user, _ -> createDailyBucket(ttsUserDaily));

        ConsumptionProbe probe = perUser.tryConsumeAndReturnRemaining(1);
        if (!probe.isConsumed()) {
            return probe;
        }
        return (translate ? translateGlobalDaily : ttsGlobalDaily).tryConsumeAndReturnRemaining(1);
    }

    private Bucket createDailyBucket(int capacity) {
        return Bucket.builder()
                .addLimit(Bandwidth.builder()
                        .capacity(capacity)
                        .refillIntervally(capacity, Duration.ofDays(1))
                        .build())
                .build();
    }
}