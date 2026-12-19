package com.just.AiAutomationTranslater.translatorservice.authuser.event;

import com.just.AiAutomationTranslater.translatorservice.common.LogMasking;
import org.jspecify.annotations.NonNull;

import java.util.Locale;

public record VerificationEmailEvent(String email, String username, String code, Locale locale) {

    public VerificationEmailEvent(String email, String username, String code) {
        this(email, username, code, Locale.ENGLISH);
    }

    public VerificationEmailEvent {
        locale = locale == null ? Locale.ENGLISH : locale;
    }

    // The generated toString() would include the plaintext OTP. Never print it.
    @Override
    public @NonNull String toString() {
        return "VerificationEmailEvent[email=" + LogMasking.maskEmail(email) + "]";
    }
}