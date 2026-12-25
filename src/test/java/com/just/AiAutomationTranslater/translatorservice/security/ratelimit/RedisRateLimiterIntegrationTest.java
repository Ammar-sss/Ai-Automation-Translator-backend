package com.just.AiAutomationTranslater.translatorservice.security.ratelimit;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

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
        URI redisUri = URI.create(redisUrl);
        RedisStandaloneConfiguration redisConfiguration =
                new RedisStandaloneConfiguration(redisUri.getHost(), redisUri.getPort());
        LettuceConnectionFactory connectionFactory = new LettuceConnectionFactory(redisConfiguration);
        connectionFactory.afterPropertiesSet();
        StringRedisTemplate redisTemplate = new StringRedisTemplate(connectionFactory);
        redisTemplate.afterPropertiesSet();

        try {
            RedisRateLimiter firstInstance = new RedisRateLimiter(redisTemplate);
            RedisRateLimiter secondInstance = new RedisRateLimiter(redisTemplate);

            assertThat(firstInstance.consumeToken(tokenKey, 1, Duration.ofMinutes(1)).allowed()).isTrue();
            assertThat(secondInstance.consumeToken(tokenKey, 1, Duration.ofMinutes(1)).allowed()).isFalse();
            assertThat(firstInstance.consumeDaily(dailyKey, 1).allowed()).isTrue();
            assertThat(secondInstance.consumeDaily(dailyKey, 1).allowed()).isFalse();
        } finally {
            try {
                redisTemplate.delete(tokenKey);
                redisTemplate.delete(dailyKey);
            } finally {
                connectionFactory.destroy();
            }
        }
    }
}
