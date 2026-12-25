package com.just.AiAutomationTranslater.translatorservice.authuser.event;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordResetEmailEventTest {

    @Test
    void toStringDoesNotExposeTheResetCode() {
        PasswordResetEmailEvent event = new PasswordResetEmailEvent(
                "alice@example.com", "Alice", "123456", Locale.ENGLISH, 10);

        assertThat(event.toString()).doesNotContain("123456");
    }
}