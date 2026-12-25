package com.just.AiAutomationTranslater.translatorservice.exceptions;

import org.springframework.http.HttpStatus;

public class DailyQuotaExceededException extends ApiException {

    private final long retryAfterMillis;

    public DailyQuotaExceededException(long retryAfterMillis) {
        super(HttpStatus.TOO_MANY_REQUESTS, "error.daily.quota.exceeded");
        this.retryAfterMillis = retryAfterMillis;
    }

    public long getRetryAfterMillis() {
        return retryAfterMillis;
    }
}
