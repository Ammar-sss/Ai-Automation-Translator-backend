package com.just.AiAutomationTranslater.translatorservice.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.cors.CorsConfiguration;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CorsConfigTest {

    @Test
    void exposesRateLimitHeadersToAllowedOrigins() {
        CorsConfiguration configuration = new CorsConfig()
                .corsConfigurationSource(List.of("https://client.example"))
                .getCorsConfiguration(new MockHttpServletRequest("GET", "/api/v1/translate"));

        assertThat(configuration).isNotNull();
        assertThat(configuration.getExposedHeaders())
                .containsExactly("Retry-After", "X-Rate-Limit-Remaining");
    }
}
