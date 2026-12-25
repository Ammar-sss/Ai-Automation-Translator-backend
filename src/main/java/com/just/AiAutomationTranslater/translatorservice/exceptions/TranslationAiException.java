package com.just.AiAutomationTranslater.translatorservice.exceptions;

import org.springframework.http.HttpStatus;

public class TranslationAiException extends ApiException {
    public TranslationAiException(String message) {
        super(HttpStatus.BAD_GATEWAY, message);
    }
}
