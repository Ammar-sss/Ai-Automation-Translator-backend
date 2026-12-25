package com.just.AiAutomationTranslater.translatorservice.common;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EmailNormalizerTest {

    @Test
    void normalizeTrimsAndLowercasesUsingRootLocale() {
        assertThat(EmailNormalizer.normalize("  Example@DOMAIN.COM  "))
                .isEqualTo("example@domain.com");
    }

    @Test
    void normalizePreservesNull() {
        assertThat(EmailNormalizer.normalize(null)).isNull();
    }
}