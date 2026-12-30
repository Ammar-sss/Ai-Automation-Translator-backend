package com.just.AiAutomationTranslater.translatorservice.exceptions;

public class AccountLinkRequiredException extends ConflictException {

    public AccountLinkRequiredException(String message) {
        super(message);
    }
}