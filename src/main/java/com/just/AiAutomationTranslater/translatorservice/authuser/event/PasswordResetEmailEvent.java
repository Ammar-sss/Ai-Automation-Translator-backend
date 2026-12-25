package com.just.AiAutomationTranslater.translatorservice.authuser.event;

import com.just.AiAutomationTranslater.translatorservice.common.LogMasking;
import org.jspecify.annotations.NonNull;

import java.time.Instant;
import java.util.Locale;

public record PasswordResetEmailEvent(
        String email, String username, String code, Locale locale, long expirationMinutes, Instant expiresAt) {

    public PasswordResetEmailEvent(
            String email, String username, String code, Locale locale, long expirationMinutes) {
        this(email, username, code, locale, expirationMinutes, null);
    }

    public PasswordResetEmailEvent {
        locale = locale == null ? Locale.ENGLISH : locale;
    }

    @Override
    public @NonNull String toString() {
        return "PasswordResetEmailEvent[email=" + LogMasking.maskEmail(email) + "]";
    }
}