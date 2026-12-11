package com.just.AiAutomationTranslater.translatorservice.authuser.service;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.ResendVerificationRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.VerifyEmailRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;

public interface EmailVerificationService {

    void verifyEmail(VerifyEmailRequest request);

    void resendVerification(ResendVerificationRequest request);

    boolean isDailyCapReached(User user);

    void issueVerificationCode(User user);
}
