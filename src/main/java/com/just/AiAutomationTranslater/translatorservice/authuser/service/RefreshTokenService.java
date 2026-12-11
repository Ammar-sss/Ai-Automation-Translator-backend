package com.just.AiAutomationTranslater.translatorservice.authuser.service;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.LoginResponse;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;

public interface RefreshTokenService {

    LoginResponse createSession(User user);

    LoginResponse refreshToken(String refreshToken);

    void logout(String refreshToken);
}
