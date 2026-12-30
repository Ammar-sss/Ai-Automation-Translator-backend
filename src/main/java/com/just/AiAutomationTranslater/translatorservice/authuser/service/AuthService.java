package com.just.AiAutomationTranslater.translatorservice.authuser.service;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.*;

public interface AuthService {
    LoginResponse login(LoginRequest loginRequest);
    void register(RegisterRequest registerRequest);
    SocialNonceResponse issueSocialNonce(String provider);
    LoginResponse socialLogin(SocialLoginRequest request);
    LoginResponse linkSocialIdentity(Long currentUserId, SocialLoginRequest request);
}
