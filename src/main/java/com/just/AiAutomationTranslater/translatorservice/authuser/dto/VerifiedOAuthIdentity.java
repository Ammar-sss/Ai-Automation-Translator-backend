package com.just.AiAutomationTranslater.translatorservice.authuser.dto;

public record VerifiedOAuthIdentity(
        String provider,
        String issuer,
        String subject,
        String email,
        String name) {
}