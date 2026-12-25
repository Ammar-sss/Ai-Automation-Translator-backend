package com.just.AiAutomationTranslater.translatorservice.translation.ai;

import com.google.genai.Client;
import com.google.genai.types.HttpOptions;
import com.google.genai.types.HttpRetryOptions;
import org.junit.jupiter.api.Test;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AiConfigTest {

    private final AiConfig aiConfig = new AiConfig();

    @Test
    void googleGenAiClientSetsRequestTimeoutInMilliseconds() {
        try (Client client = aiConfig.googleGenAiClient("test-api-key", Duration.ofSeconds(10))) {
            Object apiClient = ReflectionTestUtils.getField(client, "apiClient");
            HttpOptions httpOptions = (HttpOptions) ReflectionTestUtils.getField(apiClient, "httpOptions");

            assertThat(httpOptions.timeout()).contains(10_000);
            assertThat(httpOptions.retryOptions()).contains(HttpRetryOptions.builder().attempts(1).build());
        }
    }

    @Test
    void googleGenAiClientRejectsNonPositiveTimeout() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> aiConfig.googleGenAiClient("test-api-key", Duration.ZERO));
    }

    @Test
    void googleGenAiRetryTemplateBoundsTransientFailuresToTwoAttempts() {
        RetryTemplate retryTemplate = aiConfig.googleGenAiRetryTemplate();
        AtomicInteger attempts = new AtomicInteger();

        assertThatThrownBy(() -> retryTemplate.execute(() -> {
            attempts.incrementAndGet();
            throw new ResourceAccessException("provider timeout");
        }));

        assertThat(attempts).hasValue(2);
    }
}
