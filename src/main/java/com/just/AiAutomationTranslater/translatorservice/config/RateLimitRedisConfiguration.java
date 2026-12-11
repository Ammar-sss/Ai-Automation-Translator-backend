package com.just.AiAutomationTranslater.translatorservice.config;

import org.apache.commons.pool2.impl.GenericObjectPoolConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.net.URI;
import java.time.Duration;

@Configuration
public class RateLimitRedisConfiguration {

    @Bean(destroyMethod = "close")
    JedisPool rateLimitJedisPool(@Value("${app.redis.url}") String redisUrl) {
        GenericObjectPoolConfig<Jedis> poolConfig = new GenericObjectPoolConfig<>();
        poolConfig.setMaxTotal(32);
        poolConfig.setMaxIdle(16);
        poolConfig.setMinIdle(0);
        poolConfig.setMaxWait(Duration.ofMillis(200));
        return new JedisPool(poolConfig, URI.create(redisUrl), 1_000, 1_000);
    }
}
