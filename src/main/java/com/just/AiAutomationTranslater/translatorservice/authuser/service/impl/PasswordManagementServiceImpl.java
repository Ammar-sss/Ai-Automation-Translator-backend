package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.PasswordResetToken;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.event.PasswordResetEmailEvent;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.PasswordResetTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.RefreshTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.security.PasswordPolicy;
import com.just.AiAutomationTranslater.translatorservice.authuser.security.VerificationCodeHasher;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.PasswordManagementService;
import com.just.AiAutomationTranslater.translatorservice.common.EmailNormalizer;
import com.just.AiAutomationTranslater.translatorservice.exceptions.BadRequestException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import com.just.AiAutomationTranslater.translatorservice.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class PasswordManagementServiceImpl implements PasswordManagementService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final long REQUEST_COOLDOWN_SECONDS = 60;

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final VerificationCodeHasher verificationCodeHasher;
    private final ApplicationEventPublisher eventPublisher;
    private final MessageSource messageSource;
    private final CurrentUser currentUser;

    @Value("${app.password-reset.code-expiration-minutes:10}")
    private long codeExpirationMinutes;

    @Value("${app.password-reset.max-attempts:5}")
    private int maxResetAttempts;

    @Value("${app.password-reset.max-codes-per-day:10}")
    private int maxCodesPerDay;

    @Override
    @Transactional
    public void requestPasswordReset(String email) {
        String normalizedEmail = EmailNormalizer.normalize(email);
        if (normalizedEmail == null || normalizedEmail.isBlank()) {
            return;
        }

        userRepository.findByEmailForUpdate(normalizedEmail)
                .filter(user -> user.isEnabled() && user.isEmailVerified())
                .ifPresent(this::issueResetCode);
    }

    @Override
    @Transactional(noRollbackFor = UnauthorizedAccessException.class)
    public void resetPassword(String email, String code, String newPassword) {
        PasswordPolicy.validate(newPassword);
        User user = findResettableUser(email);
        PasswordResetToken resetToken = passwordResetTokenRepository
                .findTopByUserIdOrderByCreatedAtDesc(user.getId())
                .orElseThrow(this::invalidResetCode);

        Instant now = Instant.now();
        if (resetToken.isUsed() || resetToken.isExpired()
                || passwordResetTokenRepository.incrementAttempts(resetToken.getId(), maxResetAttempts, now) == 0) {
            throw invalidResetCode();
        }

        String candidateHash = verificationCodeHasher.hash(user.getId(), code == null ? "" : code.trim());
        if (!MessageDigest.isEqual(
                candidateHash.getBytes(StandardCharsets.UTF_8),
                resetToken.getTokenHash().getBytes(StandardCharsets.UTF_8))) {
            throw invalidResetCode();
        }

        if (passwordResetTokenRepository.markUsed(resetToken.getId(), Instant.now()) == 0) {
            throw invalidResetCode();
        }

        updatePassword(user, newPassword);
    }

    @Override
    @Transactional
    public void changePassword(String currentPassword, String newPassword) {
        PasswordPolicy.validate(newPassword);
        User user = userRepository.findByIdForUpdate(currentUser.getId())
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));

        if (currentPassword == null || user.getPassword() == null
                || !passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new UnauthorizedAccessException(message("auth.invalid.credentials"));
        }

        updatePassword(user, newPassword);
    }

    private User findResettableUser(String email) {
        String normalizedEmail = EmailNormalizer.normalize(email);
        if (normalizedEmail == null || normalizedEmail.isBlank()) {
            throw invalidResetCode();
        }

        User user = userRepository.findByEmailForUpdate(normalizedEmail).orElseThrow(this::invalidResetCode);
        if (!user.isEnabled() || !user.isEmailVerified()) {
            throw invalidResetCode();
        }
        return user;
    }

    private void issueResetCode(User user) {
        Instant now = Instant.now();
        if (passwordResetTokenRepository.countByUserIdAndCreatedAtAfter(
                user.getId(), now.minus(Duration.ofHours(24))) >= maxCodesPerDay) {
            return;
        }

        boolean inCooldown = passwordResetTokenRepository.findTopByUserIdOrderByCreatedAtDesc(user.getId())
                .map(token -> token.getCreatedAt().isAfter(now.minusSeconds(REQUEST_COOLDOWN_SECONDS)))
                .orElse(false);
        if (inCooldown) {
            return;
        }

        passwordResetTokenRepository.supersedeActive(user.getId(), now);
        String code = String.format(Locale.ROOT, "%06d", SECURE_RANDOM.nextInt(1_000_000));
        Instant expiresAt = now.plus(Duration.ofMinutes(codeExpirationMinutes));
        PasswordResetToken token = PasswordResetToken.builder()
                .tokenHash(verificationCodeHasher.hash(user.getId(), code))
                .user(user)
                .expiresAt(expiresAt)
                .build();
        passwordResetTokenRepository.save(token);
        eventPublisher.publishEvent(new PasswordResetEmailEvent(
                user.getEmail(), user.getUsername(), code, LocaleContextHolder.getLocale(),
                codeExpirationMinutes, expiresAt));
    }

    private void updatePassword(User user, String newPassword) {
        if (user.getPassword() != null && passwordEncoder.matches(newPassword, user.getPassword())) {
            throw new BadRequestException(message("auth.password.must.be.different"));
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        user.setFailedAttempts(0);
        user.setLockUntil(null);
        userRepository.saveAndFlush(user);
        passwordResetTokenRepository.supersedeActive(user.getId(), Instant.now());
        refreshTokenRepository.revokeAllByUserEmail(user.getEmail(), Instant.now());
    }

    private UnauthorizedAccessException invalidResetCode() {
        return new UnauthorizedAccessException(message("password.reset.code.invalid"));
    }

    private String message(String key) {
        return messageSource.getMessage(key, null, LocaleContextHolder.getLocale());
    }
}