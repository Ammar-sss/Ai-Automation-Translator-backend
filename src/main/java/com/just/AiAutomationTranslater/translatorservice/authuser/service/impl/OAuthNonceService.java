package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.common.crypto.TokenHasher;
import com.just.AiAutomationTranslater.translatorservice.exceptions.RateLimitUnavailableException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;

@Service
public class OAuthNonceService {

    public static final long NONCE_TTL_SECONDS = 300;
    private static final String KEY_PREFIX = "translatorservice:oauth:nonce:";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Duration NONCE_TTL = Duration.ofSeconds(NONCE_TTL_SECONDS);

    private final StringRedisTemplate redisTemplate;

    public OAuthNonceService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public String issue(String provider) {
        String normalizedProvider = normalizeProvider(provider);
        byte[] randomBytes = new byte[32];
        SECURE_RANDOM.nextBytes(randomBytes);
        String nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
        try {
            redisTemplate.opsForValue().set(key(normalizedProvider, nonce), "issued", NONCE_TTL);
        } catch (DataAccessException | IllegalStateException exception) {
            throw new RateLimitUnavailableException(exception);
        }
        return nonce;
    }

    public void consume(String provider, String nonce) {
        String normalizedProvider = normalizeProvider(provider);
        if (nonce == null || nonce.isBlank()) {
            throw invalidNonce();
        }
        try {
            String issued = redisTemplate.opsForValue().getAndDelete(key(normalizedProvider, nonce));
            if (!"issued".equals(issued)) {
                throw invalidNonce();
            }
        } catch (DataAccessException | IllegalStateException exception) {
            throw new RateLimitUnavailableException(exception);
        }
    }

    private String key(String provider, String nonce) {
        return KEY_PREFIX + provider + ":" + TokenHasher.sha256(nonce);
    }

    private String normalizeProvider(String provider) {
        String normalized = provider == null ? "" : provider.trim().toLowerCase(Locale.ROOT);
        if (!"google".equals(normalized)) {
            throw invalidNonce();
        }
        return normalized;
    }

    private UnauthorizedAccessException invalidNonce() {
        return new UnauthorizedAccessException("Invalid or expired social login challenge");
    }
}