package com.just.AiAutomationTranslater.translatorservice.ai.quota;

import com.just.AiAutomationTranslater.translatorservice.common.crypto.TokenHasher;
import com.just.AiAutomationTranslater.translatorservice.common.security.AuthUserId;
import com.just.AiAutomationTranslater.translatorservice.security.ratelimit.RedisRateLimiter;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class AiQuotaServiceTest {

    private final RedisRateLimiter redisRateLimiter = mock(RedisRateLimiter.class);
    private final AiQuotaService aiQuotaService = new AiQuotaService(
            redisRateLimiter, 300, 100, 5_000, 2_000);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void translationQuotaAtomicallyReservesAuthenticatedUserAndGlobalSlots() {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("alice@example.com", null, java.util.List.of()));
        given(redisRateLimiter.consumeDailyWithGlobal(anyString(), eq(300), anyString(), eq(5_000)))
                .willReturn(new RedisRateLimiter.Consumption(true, 299, 86_400_000));

        aiQuotaService.consumeTranslationDailyQuota();

        verify(redisRateLimiter).consumeDailyWithGlobal(
                eq("translatorservice:ratelimit:daily:translate:user:user:"
                        + TokenHasher.sha256("alice@example.com")),
                eq(300),
                eq("translatorservice:ratelimit:daily:translate:global"),
                eq(5_000));
    }

    @Test
    void translationQuotaUsesTheUserIdPrincipalWhenAvailable() {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated((AuthUserId) () -> 42L, null, List.of()));
        given(redisRateLimiter.consumeDailyWithGlobal(anyString(), eq(300), anyString(), eq(5_000)))
                .willReturn(new RedisRateLimiter.Consumption(true, 299, 86_400_000));

        aiQuotaService.consumeTranslationDailyQuota();

        verify(redisRateLimiter).consumeDailyWithGlobal(
                eq("translatorservice:ratelimit:daily:translate:user:user:42"),
                eq(300),
                eq("translatorservice:ratelimit:daily:translate:global"),
                eq(5_000));
    }

    @Test
    void translationQuotaRejectsAnonymousCallBeforeTouchingRedis() {
        assertThatThrownBy(aiQuotaService::consumeTranslationDailyQuota)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("AI daily quota requires an authenticated user");

        verifyNoInteractions(redisRateLimiter);
    }
}
