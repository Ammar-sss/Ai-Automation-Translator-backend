package com.just.AiAutomationTranslater.translatorservice.security;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.net.URI;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RedisRateLimiterIntegrationTest {

    @Test
    void independentInstancesShareAtomicRateLimitState() {
        String redisUrl = System.getenv("REDIS_TEST_URL");
        Assumptions.assumeTrue(redisUrl != null && !redisUrl.isBlank());

        String suffix = UUID.randomUUID().toString();
        String tokenKey = "test:ratelimit:minute:" + suffix;
        String dailyKey = "test:ratelimit:daily:" + suffix;

        try (JedisPool pool = new JedisPool(URI.create(redisUrl))) {
            try {
                RedisRateLimiter firstInstance = new RedisRateLimiter(pool);
                RedisRateLimiter secondInstance = new RedisRateLimiter(pool);

                assertThat(firstInstance.consumeToken(tokenKey, 1, Duration.ofMinutes(1)).allowed()).isTrue();
                assertThat(secondInstance.consumeToken(tokenKey, 1, Duration.ofMinutes(1)).allowed()).isFalse();
                assertThat(firstInstance.consumeDaily(dailyKey, 1).allowed()).isTrue();
                assertThat(secondInstance.consumeDaily(dailyKey, 1).allowed()).isFalse();
            } finally {
                try (Jedis jedis = pool.getResource()) {
                    jedis.del(tokenKey, dailyKey);
                }
            }
        }
    }
}
