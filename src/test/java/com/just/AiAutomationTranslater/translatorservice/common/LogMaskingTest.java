package com.just.AiAutomationTranslater.translatorservice.common;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LogMaskingTest {

    @Test
    void maskEmail_masksLocalPartAndPreservesDomain() {
        assertThat(LogMasking.maskEmail("alice@example.com"))
                .isEqualTo("a***@example.com");
    }

    @Test
    void maskEmail_returnsFallbackForNullOrShortAddresses() {
        assertThat(LogMasking.maskEmail(null)).isEqualTo("null");
        assertThat(LogMasking.maskEmail("a@example.com")).isEqualTo("***");
        assertThat(LogMasking.maskEmail("not-an-email")).isEqualTo("***");
    }
}