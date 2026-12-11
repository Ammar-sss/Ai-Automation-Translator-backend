package com.just.AiAutomationTranslater.translatorservice.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.exceptions.JedisConnectionException;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class RedisRateLimiterTest {

    private JedisPool jedisPool;
    private Jedis jedis;
    private RedisRateLimiter rateLimiter;

    @BeforeEach
    void setUp() {
        jedisPool = mock(JedisPool.class);
        jedis = mock(Jedis.class);
        given(jedisPool.getResource()).willReturn(jedis);
        rateLimiter = new RedisRateLimiter(jedisPool);
    }

    @Test
    void consumeToken_returnsSharedBucketDecision() {
        given(jedis.eval(anyString(), anyList(), anyList())).willReturn(List.of(1L, 4L, 0L));

        RedisRateLimiter.Consumption result =
                rateLimiter.consumeToken("rate:minute:test", 5, Duration.ofMinutes(1));

        assertThat(result).isEqualTo(new RedisRateLimiter.Consumption(true, 4, 0));
        verify(jedis).eval(anyString(), anyList(), anyList());
    }

    @Test
    void consumeDaily_returnsRetryWindowWhenLimitIsReached() {
        given(jedis.eval(anyString(), anyList(), anyList())).willReturn(List.of(0L, 0L, 60_000L));

        RedisRateLimiter.Consumption result = rateLimiter.consumeDaily("rate:daily:test", 5);

        assertThat(result).isEqualTo(new RedisRateLimiter.Consumption(false, 0, 60_000));
    }

    @Test
    void consume_rejectsRequestWhenRedisIsUnavailable() {
        given(jedisPool.getResource()).willThrow(new JedisConnectionException("offline"));

        assertThatThrownBy(() -> rateLimiter.consumeToken("rate:minute:test", 5, Duration.ofMinutes(1)))
                .isInstanceOf(RateLimitUnavailableException.class);
    }
}
