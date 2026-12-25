package com.just.AiAutomationTranslater.translatorservice.exceptions;

import org.springframework.http.HttpStatus;

public class RateLimitUnavailableException extends ApiException {

    public RateLimitUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "error.rate.limit.unavailable", cause);
    }
}
