package com.just.AiAutomationTranslater.translatorservice.authuser.controller;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.LoginRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.LoginResponse;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.PasswordResetConfirmationRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.PasswordResetRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.RefreshTokenRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.RegisterRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.ResendVerificationRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.SocialLoginRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.SocialNonceRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.SocialNonceResponse;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.VerifyEmailRequest;
import com.just.AiAutomationTranslater.translatorservice.common.web.Response;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.EmailVerificationService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.RefreshTokenService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.AuthService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.PasswordManagementService;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiPaths;
import com.just.AiAutomationTranslater.translatorservice.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(ApiPaths.Auth.BASE)
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final EmailVerificationService emailVerificationService;
    private final RefreshTokenService refreshTokenService;
    private final PasswordManagementService passwordManagementService;
    private final CurrentUser currentUser;
    private final MessageSource messageSource;

    @PostMapping(ApiPaths.Auth.LOGIN_PATH)
    public ResponseEntity<Response<LoginResponse>> login(@Valid @RequestBody LoginRequest loginRequest) {
        LoginResponse response = authService.login(loginRequest);
        return ResponseEntity.ok(Response.ok(response, message("auth.login.success")));
    }

    @PostMapping(ApiPaths.Auth.SOCIAL_NONCE_PATH)
    public ResponseEntity<Response<SocialNonceResponse>> socialNonce(
            @Valid @RequestBody SocialNonceRequest request) {
        SocialNonceResponse response = authService.issueSocialNonce(request.getProvider());
        return ResponseEntity.ok(Response.ok(response, message("auth.social.nonce.issued")));
    }

    @PostMapping(ApiPaths.Auth.SOCIAL_PATH)
    public ResponseEntity<Response<LoginResponse>> socialLogin(@Valid @RequestBody SocialLoginRequest request) {
        LoginResponse response = authService.socialLogin(request);
        return ResponseEntity.ok(Response.ok(response, message("auth.login.success")));
    }

    @PostMapping(ApiPaths.Auth.SOCIAL_LINK_PATH)
    public ResponseEntity<Response<LoginResponse>> linkSocialIdentity(
            @Valid @RequestBody SocialLoginRequest request) {
        LoginResponse response = authService.linkSocialIdentity(currentUser.getId(), request);
        return ResponseEntity.ok(Response.ok(response, message("auth.login.success")));
    }

    @PostMapping(ApiPaths.Auth.REGISTER_PATH)
    public ResponseEntity<Response<Void>> register(@Valid @RequestBody RegisterRequest registerRequest) {
        authService.register(registerRequest);
        return ResponseEntity.accepted().body(Response.message(
                202,
                message("auth.register.accepted")));
    }

    @PostMapping(ApiPaths.Auth.REFRESH_PATH)
    public ResponseEntity<Response<LoginResponse>> refreshToken(@Valid @RequestBody RefreshTokenRequest request) {
        LoginResponse response = refreshTokenService.refreshToken(request.getRefreshToken());
        return ResponseEntity.ok(Response.ok(response, message("auth.token.refreshed")));
    }

    @PostMapping(ApiPaths.Auth.LOGOUT_PATH)
    public ResponseEntity<Response<Void>> logout(@Valid @RequestBody RefreshTokenRequest request) {
        refreshTokenService.logout(request.getRefreshToken());
        return ResponseEntity.ok(Response.message(200, message("auth.logout.success")));
    }

    @PostMapping(ApiPaths.Auth.VERIFY_EMAIL_PATH)
    public ResponseEntity<Response<Void>> verifyEmail(@Valid @RequestBody VerifyEmailRequest request) {
        emailVerificationService.verifyEmail(request);
        return ResponseEntity.ok(Response.message(200, message("auth.email.verified")));
    }

    @PostMapping(ApiPaths.Auth.RESEND_VERIFICATION_PATH)
    public ResponseEntity<Response<Void>> resendVerification(@Valid @RequestBody ResendVerificationRequest request) {
        emailVerificationService.resendVerification(request);
        return ResponseEntity.ok(Response.message(200,
                message("auth.verification.resent")));
    }

    @PostMapping(ApiPaths.Auth.PASSWORD_FORGOT_PATH)
    public ResponseEntity<Response<Void>> requestPasswordReset(@Valid @RequestBody PasswordResetRequest request) {
        passwordManagementService.requestPasswordReset(request.getEmail());
        return ResponseEntity.accepted().body(Response.message(202, message("auth.password.reset.requested")));
    }

    @PostMapping(ApiPaths.Auth.PASSWORD_RESET_PATH)
    public ResponseEntity<Response<Void>> resetPassword(
            @Valid @RequestBody PasswordResetConfirmationRequest request) {
        passwordManagementService.resetPassword(request.getEmail(), request.getCode(), request.getNewPassword());
        return ResponseEntity.ok(Response.message(200, message("auth.password.reset")));
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }
}