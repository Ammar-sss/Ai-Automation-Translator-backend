package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.common.crypto.TokenHasher;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class OAuthNonceServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private OAuthNonceService service;

    @BeforeEach
    void setUp() {
        service = new OAuthNonceService(redisTemplate);
        given(redisTemplate.opsForValue()).willReturn(valueOperations);
    }

    @Test
    void issueCreatesRandomChallengeAndStoresOnlyItsHashWithExpiry() {
        String nonce = service.issue(" GOOGLE ");

        assertThat(nonce).hasSize(43).matches("[A-Za-z0-9_-]+");
        verify(valueOperations).set(
                "translatorservice:oauth:nonce:google:" + TokenHasher.sha256(nonce),
                "issued",
                Duration.ofSeconds(OAuthNonceService.NONCE_TTL_SECONDS));
    }

    @Test
    void consumeDeletesChallengeExactlyOnce() {
        given(valueOperations.getAndDelete("translatorservice:oauth:nonce:google:" + TokenHasher.sha256("nonce")))
                .willReturn("issued");

        service.consume("google", "nonce");

        verify(valueOperations).getAndDelete(
                "translatorservice:oauth:nonce:google:" + TokenHasher.sha256("nonce"));
    }

    @Test
    void consumeRejectsMissingOrAlreadyConsumedChallenge() {
        given(valueOperations.getAndDelete("translatorservice:oauth:nonce:google:" + TokenHasher.sha256("nonce")))
                .willReturn(null);

        assertThatThrownBy(() -> service.consume("google", "nonce"))
                .isInstanceOf(UnauthorizedAccessException.class)
                .hasMessage("Invalid or expired social login challenge");
    }

}