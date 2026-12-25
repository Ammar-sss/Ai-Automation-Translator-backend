package com.just.AiAutomationTranslater.translatorservice.translation.ai;

import com.google.genai.Client;
import com.google.genai.types.HttpOptions;
import com.google.genai.types.HttpRetryOptions;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.template.st.StTemplateRenderer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.web.client.ResourceAccessException;

import java.time.Duration;

@Configuration
public class AiConfig {

    @Bean(destroyMethod = "close")
    Client googleGenAiClient(
            @Value("${spring.ai.google.genai.api-key}") String apiKey,
            @Value("${app.ai.request-timeout}") Duration requestTimeout) {
        long timeoutMillis = requestTimeout.toMillis();
        if (timeoutMillis <= 0 || timeoutMillis > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("AI request timeout must be between 1ms and "
                    + Integer.MAX_VALUE + "ms");
        }

        return Client.builder()
                .apiKey(apiKey)
                .httpOptions(HttpOptions.builder()
                        .timeout((int) timeoutMillis)
                        .retryOptions(HttpRetryOptions.builder().attempts(1).build())
                        .build())
                .build();
    }

    @Bean
    RetryTemplate googleGenAiRetryTemplate() {
        RetryPolicy policy = RetryPolicy.builder()
                .maxRetries(1)
                .delay(Duration.ofMillis(200))
                .includes(TransientAiException.class, ResourceAccessException.class)
                .build();
        return new RetryTemplate(policy);
    }

    @Bean
    ChatClient chatClient(ChatClient.Builder chatClient) {
        return chatClient
                .defaultSystem("You are a precise translation and dictionary assistant. Respond only with the requested structure.")
                .defaultTemplateRenderer(StTemplateRenderer.builder()
                        .startDelimiterToken('<')
                        .endDelimiterToken('>')
                        .build())
                .build();
    }
}
