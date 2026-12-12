package com.just.AiAutomationTranslater.translatorservice.security;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;

@Component
public class RedisRateLimiter {

    private static final long DAILY_WINDOW_MILLIS = Duration.ofDays(1).toMillis();

    private static final String TOKEN_BUCKET_SCRIPT = """
            local capacity = tonumber(ARGV[1])
            local period = tonumber(ARGV[2])
            local time = redis.call('TIME')
            local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
            local values = redis.call('HMGET', KEYS[1], 'tokens', 'updated')
            local tokens = tonumber(values[1]) or capacity
            local updated = tonumber(values[2]) or now
            local elapsed = math.max(0, now - updated)
            tokens = math.min(capacity, tokens + elapsed * capacity / period)
            local consumed = 0
            local wait = 0
            if tokens >= 1 then
                tokens = tokens - 1
                consumed = 1
            else
                wait = math.ceil((1 - tokens) * period / capacity)
            end
            redis.call('HSET', KEYS[1], 'tokens', tokens, 'updated', now)
            redis.call('PEXPIRE', KEYS[1], period * 2)
            return {consumed, math.floor(tokens), wait}
            """;

    private static final String DAILY_LIMIT_SCRIPT = """
            local limit = tonumber(ARGV[1])
            local window = tonumber(ARGV[2])
            local current = tonumber(redis.call('GET', KEYS[1]))
            if not current then
                redis.call('SET', KEYS[1], 1, 'PX', window)
                return {1, limit - 1, window}
            end
            local ttl = redis.call('PTTL', KEYS[1])
            if current >= limit then
                return {0, 0, math.max(1, ttl)}
            end
            current = redis.call('INCR', KEYS[1])
            return {1, limit - current, math.max(1, ttl)}
            """;

    private static final RedisScript<List> TOKEN_BUCKET_REDIS_SCRIPT =
            new DefaultRedisScript<>(TOKEN_BUCKET_SCRIPT, List.class);
    private static final RedisScript<List> DAILY_LIMIT_REDIS_SCRIPT =
            new DefaultRedisScript<>(DAILY_LIMIT_SCRIPT, List.class);

    private final StringRedisTemplate redisTemplate;

    public RedisRateLimiter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public Consumption consumeToken(String key, int capacity, Duration refillPeriod) {
        if (capacity < 1 || refillPeriod.isZero() || refillPeriod.isNegative()
                || refillPeriod.toMillis() < 1) {
            throw new IllegalArgumentException("Rate limit capacity and refill period must be positive");
        }
        return evaluate(
                TOKEN_BUCKET_REDIS_SCRIPT,
                key,
                Integer.toString(capacity),
                Long.toString(refillPeriod.toMillis()));
    }

    public Consumption consumeDaily(String key, int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("Daily rate limit must be positive");
        }
        return evaluate(
                DAILY_LIMIT_REDIS_SCRIPT,
                key,
                Integer.toString(limit),
                Long.toString(DAILY_WINDOW_MILLIS));
    }

    private Consumption evaluate(RedisScript<List> script, String key, String... arguments) {
        try {
            List<?> values = redisTemplate.execute(script, List.of(key), (Object[]) arguments);
            if (values == null || values.size() != 3
                    || values.stream().anyMatch(value -> !(value instanceof Number)
                    && !(value instanceof String))) {
                throw new IllegalStateException("Redis returned an invalid rate-limit result");
            }
            return new Consumption(
                    Long.parseLong(values.get(0).toString()) == 1,
                    Long.parseLong(values.get(1).toString()),
                    Long.parseLong(values.get(2).toString()));
        } catch (DataAccessException | IllegalStateException | NumberFormatException e) {
            throw new RateLimitUnavailableException(e);
        }
    }

    public record Consumption(boolean allowed, long remaining, long retryAfterMillis) {
    }
}
