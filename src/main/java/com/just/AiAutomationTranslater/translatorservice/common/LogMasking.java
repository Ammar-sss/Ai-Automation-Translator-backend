package com.just.AiAutomationTranslater.translatorservice.common;

public final class LogMasking {

    private LogMasking() {}

    public static String maskEmail(String email) {
        if (email == null) return "null";
        int at = email.indexOf('@');
        return at <= 1 ? "***" : email.charAt(0) + "***" + email.substring(at);
    }
}