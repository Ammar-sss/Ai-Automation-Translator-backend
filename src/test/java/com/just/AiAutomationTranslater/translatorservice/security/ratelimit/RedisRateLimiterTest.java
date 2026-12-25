package com.just.AiAutomationTranslater.translatorservice.security.ratelimit;

import com.just.AiAutomationTranslater.translatorservice.exceptions.RateLimitUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class RedisRateLimiterTest {

    private StringRedisTemplate redisTemplate;
    private RedisRateLimiter rateLimiter;

    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        rateLimiter = new RedisRateLimiter(redisTemplate);
    }

    @Test
    void consumeToken_returnsSharedBucketDecision() {
        given(redisTemplate.execute(
                any(RedisScript.class), anyList(), any(Object[].class)))
                .willReturn(List.of(1L, 4L, 0L));

        RedisRateLimiter.Consumption result =
                rateLimiter.consumeToken("rate:minute:test", 5, Duration.ofMinutes(1));

        assertThat(result).isEqualTo(new RedisRateLimiter.Consumption(true, 4, 0));
        verify(redisTemplate).execute(any(RedisScript.class), anyList(), any(Object[].class));
    }

    @Test
    void consumeDaily_returnsRetryWindowWhenLimitIsReached() {
        given(redisTemplate.execute(
                any(RedisScript.class), anyList(), any(Object[].class)))
                .willReturn(List.of("0", "0", "60000"));

        RedisRateLimiter.Consumption result = rateLimiter.consumeDaily("rate:daily:test", 5);

        assertThat(result).isEqualTo(new RedisRateLimiter.Consumption(false, 0, 60_000));
    }

    @Test
    void consumeDailyWithGlobalReservesUserAndGlobalQuotaAtomically() {
        given(redisTemplate.execute(
                any(RedisScript.class), anyList(), any(Object[].class)))
                .willReturn(List.of(1L, 4L, 86_400_000L));

        RedisRateLimiter.Consumption result = rateLimiter.consumeDailyWithGlobal(
                "rate:daily:translate:user:123", 10, "rate:daily:translate:global", 50);

        assertThat(result).isEqualTo(new RedisRateLimiter.Consumption(true, 4, 86_400_000));
        verify(redisTemplate).execute(
                any(RedisScript.class),
                org.mockito.ArgumentMatchers.eq(List.of(
                        "rate:daily:translate:user:123", "rate:daily:translate:global")),
                org.mockito.ArgumentMatchers.eq("10"),
                org.mockito.ArgumentMatchers.eq("50"),
                org.mockito.ArgumentMatchers.eq("86400000"));
    }

    @Test
    void refundDailyWithGlobalRunsAtomicRefundScript() {
        given(redisTemplate.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .willReturn(1L);

        rateLimiter.refundDailyWithGlobal(
                "rate:daily:translate:user:123", "rate:daily:translate:global");

        verify(redisTemplate).execute(any(RedisScript.class), anyList(), any(Object[].class));
    }

    @Test
    void consume_rejectsRequestWhenRedisIsUnavailable() {
        given(redisTemplate.execute(
                any(RedisScript.class), anyList(), any(Object[].class)))
                .willThrow(new RedisConnectionFailureException("offline"));

        assertThatThrownBy(() -> rateLimiter.consumeToken("rate:minute:test", 5, Duration.ofMinutes(1)))
                .isInstanceOf(RateLimitUnavailableException.class);
    }

    @Test
    void consume_rejectsMalformedRedisResultAsUnavailable() {
        given(redisTemplate.execute(
                any(RedisScript.class), anyList(), any(Object[].class)))
                .willReturn(List.of("not-a-number", 4L, 0L));

        assertThatThrownBy(() -> rateLimiter.consumeToken("rate:minute:test", 5, Duration.ofMinutes(1)))
                .isInstanceOf(RateLimitUnavailableException.class)
                .hasCauseInstanceOf(NumberFormatException.class);
    }

    @Test
    void consume_rejectsRedisResultWithWrongShapeAsUnavailable() {
        given(redisTemplate.execute(
                any(RedisScript.class), anyList(), any(Object[].class)))
                .willReturn(List.of(1L, 4L));

        assertThatThrownBy(() -> rateLimiter.consumeDaily("rate:daily:test", 5))
                .isInstanceOf(RateLimitUnavailableException.class)
                .hasCauseInstanceOf(IllegalStateException.class);
    }
}
