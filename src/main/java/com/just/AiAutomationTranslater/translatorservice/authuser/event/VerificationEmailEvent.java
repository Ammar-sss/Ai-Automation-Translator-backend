package com.just.AiAutomationTranslater.translatorservice.authuser.event;

import com.just.AiAutomationTranslater.translatorservice.common.LogMasking;

public record VerificationEmailEvent(String email, String username, String code) {

    // The generated toString() would include the plaintext OTP. Never print it.
    @Override
    public String toString() {
        return "VerificationEmailEvent[email=" + LogMasking.maskEmail(email) + "]";
    }
}