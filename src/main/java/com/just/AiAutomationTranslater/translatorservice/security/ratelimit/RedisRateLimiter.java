package com.just.AiAutomationTranslater.translatorservice.security.ratelimit;

import com.just.AiAutomationTranslater.translatorservice.exceptions.RateLimitUnavailableException;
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

    private static final String DAILY_USER_GLOBAL_SCRIPT = """
            local userLimit = tonumber(ARGV[1])
            local globalLimit = tonumber(ARGV[2])
            local window = tonumber(ARGV[3])
            local userCurrent = tonumber(redis.call('GET', KEYS[1])) or 0
            local globalCurrent = tonumber(redis.call('GET', KEYS[2])) or 0
            if userCurrent >= userLimit then
                return {0, 0, math.max(1, redis.call('PTTL', KEYS[1]))}
            end
            if globalCurrent >= globalLimit then
                return {0, 0, math.max(1, redis.call('PTTL', KEYS[2]))}
            end
            userCurrent = redis.call('INCR', KEYS[1])
            globalCurrent = redis.call('INCR', KEYS[2])
            if userCurrent == 1 then redis.call('PEXPIRE', KEYS[1], window) end
            if globalCurrent == 1 then redis.call('PEXPIRE', KEYS[2], window) end
            return {1, math.min(userLimit - userCurrent, globalLimit - globalCurrent), window}
            """;

    private static final String REFUND_DAILY_USER_GLOBAL_SCRIPT = """
            for i = 1, #KEYS do
                local current = tonumber(redis.call('GET', KEYS[i]))
                if current and current > 0 then
                    if current == 1 then
                        redis.call('DEL', KEYS[i])
                    else
                        redis.call('DECR', KEYS[i])
                    end
                end
            end
            return 1
            """;

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> TOKEN_BUCKET_REDIS_SCRIPT =
            new DefaultRedisScript<>(TOKEN_BUCKET_SCRIPT, List.class);
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> DAILY_LIMIT_REDIS_SCRIPT =
            new DefaultRedisScript<>(DAILY_LIMIT_SCRIPT, List.class);
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> DAILY_USER_GLOBAL_REDIS_SCRIPT =
            new DefaultRedisScript<>(DAILY_USER_GLOBAL_SCRIPT, List.class);
    private static final RedisScript<Long> REFUND_DAILY_USER_GLOBAL_REDIS_SCRIPT =
            new DefaultRedisScript<>(REFUND_DAILY_USER_GLOBAL_SCRIPT, Long.class);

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

    public Consumption consumeDailyWithGlobal(
            String userKey, int userLimit, String globalKey, int globalLimit) {
        if (userLimit < 1 || globalLimit < 1) {
            throw new IllegalArgumentException("Daily rate limits must be positive");
        }
        try {
            List<?> values = redisTemplate.execute(
                    DAILY_USER_GLOBAL_REDIS_SCRIPT,
                    List.of(userKey, globalKey),
                    Integer.toString(userLimit),
                    Integer.toString(globalLimit),
                    Long.toString(DAILY_WINDOW_MILLIS));
            return parseConsumption(values);
        } catch (DataAccessException | IllegalStateException | NumberFormatException e) {
            throw new RateLimitUnavailableException(e);
        }
    }

    public void refundDailyWithGlobal(String userKey, String globalKey) {
        try {
            Long refunded = redisTemplate.execute(
                    REFUND_DAILY_USER_GLOBAL_REDIS_SCRIPT,
                    List.of(userKey, globalKey));
            if (refunded == null || refunded != 1L) {
                throw new IllegalStateException("Redis did not confirm the quota refund");
            }
        } catch (DataAccessException | IllegalStateException e) {
            throw new RateLimitUnavailableException(e);
        }
    }

    @SuppressWarnings("rawtypes")
    private Consumption evaluate(RedisScript<List> script, String key, String... arguments) {
        try {
            List<?> values = redisTemplate.execute(script, List.of(key), (Object[]) arguments);
            return parseConsumption(values);
        } catch (DataAccessException | IllegalStateException | NumberFormatException e) {
            throw new RateLimitUnavailableException(e);
        }
    }

    private Consumption parseConsumption(List<?> values) {
        if (values == null || values.size() != 3
                || values.stream().anyMatch(value -> !(value instanceof Number)
                && !(value instanceof String))) {
            throw new IllegalStateException("Redis returned an invalid rate-limit result");
        }
        return new Consumption(
                Long.parseLong(values.get(0).toString()) == 1,
                Long.parseLong(values.get(1).toString()),
                Long.parseLong(values.get(2).toString()));
    }

    public record Consumption(boolean allowed, long remaining, long retryAfterMillis) {
    }
}
