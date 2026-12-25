package com.just.AiAutomationTranslater.translatorservice.exceptions;

import org.springframework.http.HttpStatus;

public class UnauthorizedAccessException extends ApiException {
    public UnauthorizedAccessException(String message) {
        super(HttpStatus.UNAUTHORIZED, message);
    }
}
