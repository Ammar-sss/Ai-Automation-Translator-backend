package com.just.AiAutomationTranslater.translatorservice.security;

import com.just.AiAutomationTranslater.translatorservice.authuser.security.AuthUser;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class AiQuotaService {

    private static final String KEY_PREFIX = "translatorservice:ratelimit:daily:";

    private final RedisRateLimiter redisRateLimiter;
    private final int translateUserDaily;
    private final int ttsUserDaily;
    private final int translateGlobalDaily;
    private final int ttsGlobalDaily;

    public AiQuotaService(
            RedisRateLimiter redisRateLimiter,
            @Value("${app.quota.translate-per-user-daily:300}") int translateUserDaily,
            @Value("${app.quota.tts-per-user-daily:100}") int ttsUserDaily,
            @Value("${app.quota.translate-global-daily:5000}") int translateGlobalDaily,
            @Value("${app.quota.tts-global-daily:2000}") int ttsGlobalDaily) {
        this.redisRateLimiter = redisRateLimiter;
        this.translateUserDaily = translateUserDaily;
        this.ttsUserDaily = ttsUserDaily;
        this.translateGlobalDaily = translateGlobalDaily;
        this.ttsGlobalDaily = ttsGlobalDaily;
    }

    public void consumeTranslationDailyQuota() {
        consume("translate", translateUserDaily, translateGlobalDaily);
    }

    public void refundTranslationDailyQuota() {
        refund("translate");
    }

    public void consumeTtsDailyQuota() {
        consume("tts", ttsUserDaily, ttsGlobalDaily);
    }

    public void refundTtsDailyQuota() {
        refund("tts");
    }

    private void consume(String feature, int userLimit, int globalLimit) {
        String userKey = userDailyKey(feature);
        RedisRateLimiter.Consumption result = redisRateLimiter.consumeDailyWithGlobal(
                userKey,
                userLimit,
                globalDailyKey(feature),
                globalLimit);
        if (!result.allowed()) {
            throw new DailyQuotaExceededException(result.retryAfterMillis());
        }
    }

    private void refund(String feature) {
        try {
            redisRateLimiter.refundDailyWithGlobal(userDailyKey(feature), globalDailyKey(feature));
        } catch (RateLimitUnavailableException e) {
            log.error("Could not refund {} daily quota after provider failure", feature, e);
        }
    }

    private String userDailyKey(String feature) {
        return KEY_PREFIX + feature + ":user:" + authenticatedUserKey();
    }

    private String globalDailyKey(String feature) {
        return KEY_PREFIX + feature + ":global";
    }

    private String authenticatedUserKey() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            throw new IllegalStateException("AI daily quota requires an authenticated user");
        }
        if (authentication.getPrincipal() instanceof AuthUser authUser
                && authUser.getUser().getId() != null) {
            return "user:" + authUser.getUser().getId();
        }
        if (authentication.getName() != null && !authentication.getName().isBlank()) {
            return "user:" + TokenHasher.sha256(authentication.getName());
        }
        throw new IllegalStateException("Authenticated principal has no stable quota identity");
    }
}
