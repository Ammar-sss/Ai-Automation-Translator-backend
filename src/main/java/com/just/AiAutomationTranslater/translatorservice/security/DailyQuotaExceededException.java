package com.just.AiAutomationTranslater.translatorservice.security;

public class DailyQuotaExceededException extends RuntimeException {

    private final long retryAfterMillis;

    public DailyQuotaExceededException(long retryAfterMillis) {
        super("Daily limit reached. Please try again later.");
        this.retryAfterMillis = retryAfterMillis;
    }

    public long getRetryAfterMillis() {
        return retryAfterMillis;
    }
}
