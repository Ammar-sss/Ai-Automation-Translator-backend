package com.just.AiAutomationTranslater.translatorservice.exceptions;

import org.springframework.http.HttpStatus;

public class TtsException extends ApiException {
    public TtsException(String message) {
        super(HttpStatus.BAD_GATEWAY, message);
    }
}
