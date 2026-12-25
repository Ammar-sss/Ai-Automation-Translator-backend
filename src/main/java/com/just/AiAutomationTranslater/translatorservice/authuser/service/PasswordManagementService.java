package com.just.AiAutomationTranslater.translatorservice.authuser.service;

public interface PasswordManagementService {
    void requestPasswordReset(String email);
    void resetPassword(String email, String code, String newPassword);
    void changePassword(String currentPassword, String newPassword);
}
