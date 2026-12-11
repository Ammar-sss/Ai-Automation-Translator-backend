package com.just.AiAutomationTranslater.translatorservice.authuser.service;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.*;

public interface AuthService {
    LoginResponse login(LoginRequest loginRequest);
    UserDTO register(RegisterRequest registerRequest);
    LoginResponse refreshToken(String refreshToken);
    void logout(String refreshToken);
    void verifyEmail(VerifyEmailRequest request);
    void resendVerification(ResendVerificationRequest request);
}
