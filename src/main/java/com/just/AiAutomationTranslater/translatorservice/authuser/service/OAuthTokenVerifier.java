package com.just.AiAutomationTranslater.translatorservice.authuser.service;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.VerifiedOAuthIdentity;

public interface OAuthTokenVerifier {

    VerifiedOAuthIdentity verify(String provider, String idToken, String expectedNonce);
}