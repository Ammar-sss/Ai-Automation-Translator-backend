package com.just.AiAutomationTranslater.translatorservice.exceptions;

import org.springframework.http.HttpStatus;

public class UnrecognizedTermException extends ApiException {
    public UnrecognizedTermException(String message) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, message);
    }
}
