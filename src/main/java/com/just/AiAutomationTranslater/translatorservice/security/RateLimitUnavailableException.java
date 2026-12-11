package com.just.AiAutomationTranslater.translatorservice.security;

public class RateLimitUnavailableException extends RuntimeException {

    public RateLimitUnavailableException(Throwable cause) {
        super("Shared rate limiter is unavailable", cause);
    }
}
