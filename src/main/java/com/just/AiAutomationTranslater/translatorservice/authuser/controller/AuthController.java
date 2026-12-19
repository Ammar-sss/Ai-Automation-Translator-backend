package com.just.AiAutomationTranslater.translatorservice.authuser.controller;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.LoginRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.LoginResponse;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.RefreshTokenRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.RegisterRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.ResendVerificationRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.VerifyEmailRequest;
import com.just.AiAutomationTranslater.translatorservice.res.Response;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.EmailVerificationService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.RefreshTokenService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final EmailVerificationService emailVerificationService;
    private final RefreshTokenService refreshTokenService;
    private final MessageSource messageSource;

    @PostMapping("/login")
    public ResponseEntity<Response<LoginResponse>> login(@Valid @RequestBody LoginRequest loginRequest) {
        LoginResponse response = authService.login(loginRequest);
        return ResponseEntity.ok(Response.ok(response, message("auth.login.success")));
    }

    @PostMapping("/register")
    public ResponseEntity<Response<Void>> register(@Valid @RequestBody RegisterRequest registerRequest) {
        authService.register(registerRequest);
        return ResponseEntity.accepted().body(Response.message(
                202,
                message("auth.register.accepted")));
    }

    @PostMapping("/refresh")
    public ResponseEntity<Response<LoginResponse>> refreshToken(@Valid @RequestBody RefreshTokenRequest request) {
        LoginResponse response = refreshTokenService.refreshToken(request.getRefreshToken());
        return ResponseEntity.ok(Response.ok(response, message("auth.token.refreshed")));
    }

    @PostMapping("/logout")
    public ResponseEntity<Response<Void>> logout(@Valid @RequestBody RefreshTokenRequest request) {
        refreshTokenService.logout(request.getRefreshToken());
        return ResponseEntity.ok(Response.message(200, message("auth.logout.success")));
    }

    @PostMapping("/verify-email")
    public ResponseEntity<Response<Void>> verifyEmail(@Valid @RequestBody VerifyEmailRequest request) {
        emailVerificationService.verifyEmail(request);
        return ResponseEntity.ok(Response.message(200, message("auth.email.verified")));
    }

    @PostMapping("/resend-verification")
    public ResponseEntity<Response<Void>> resendVerification(@Valid @RequestBody ResendVerificationRequest request) {
        emailVerificationService.resendVerification(request);
        return ResponseEntity.ok(Response.message(200,
                message("auth.verification.resent")));
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }
}