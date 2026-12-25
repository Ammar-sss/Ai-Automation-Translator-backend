package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.ResendVerificationRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.VerifyEmailRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.VerificationToken;
import com.just.AiAutomationTranslater.translatorservice.authuser.event.VerificationEmailEvent;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.VerificationTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.EmailVerificationService;
import com.just.AiAutomationTranslater.translatorservice.authuser.security.PasswordPolicy;
import com.just.AiAutomationTranslater.translatorservice.common.EmailNormalizer;
import com.just.AiAutomationTranslater.translatorservice.authuser.security.VerificationCodeHasher;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class EmailVerificationServiceImpl implements EmailVerificationService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final long RESEND_COOLDOWN_SECONDS = 60;

    private final UserRepository userRepository;
    private final VerificationTokenRepository verificationTokenRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final VerificationCodeHasher verificationCodeHasher;
    private final MessageSource messageSource;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.verification.code-expiration-minutes:3}")
    private long codeExpirationMinutes;

    @Value("${app.verification.max-attempts:5}")
    private int maxVerificationAttempts;

    @Value("${app.verification.max-codes-per-day:10}")
    private int maxCodesPerDay;

    @Override
    @Transactional(noRollbackFor = UnauthorizedAccessException.class)
    public void verifyEmail(VerifyEmailRequest request) {
        PasswordPolicy.validate(request.getPassword());
        String normalizedEmail = EmailNormalizer.normalize(request.getEmail());
        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new UnauthorizedAccessException(message()));

        if (user.isEmailVerified()) {
            throw new UnauthorizedAccessException(message());
        }

        VerificationToken token = verificationTokenRepository.findTopByUserIdOrderByCreatedAtDesc(user.getId())
                .orElseThrow(() -> new UnauthorizedAccessException(message()));

        if (token.isUsed() || token.isExpired()) {
            throw new UnauthorizedAccessException(message());
        }

        if (verificationTokenRepository.incrementAttempts(token.getId(), maxVerificationAttempts) == 0) {
            throw new UnauthorizedAccessException(message());
        }

        String candidateHash = verificationCodeHasher.hash(user.getId(), request.getCode());
        boolean matches = MessageDigest.isEqual(
                candidateHash.getBytes(StandardCharsets.UTF_8),
                token.getTokenHash().getBytes(StandardCharsets.UTF_8));

        if (!matches) {
            throw new UnauthorizedAccessException(message());
        }

        if (verificationTokenRepository.markUsed(token.getId(), Instant.now()) == 0) {
            throw new UnauthorizedAccessException(message());
        }

        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setEmailVerified(true);
        userRepository.save(user);
    }

    @Override
    public void resendVerification(ResendVerificationRequest request) {
        String normalizedEmail = EmailNormalizer.normalize(request.getEmail());
        if (normalizedEmail == null) {
            return;
        }

        userRepository.findByEmail(normalizedEmail).ifPresent(user -> {
            if (user.isEmailVerified()) {
                return;
            }

            boolean inCooldown = verificationTokenRepository.findTopByUserIdOrderByCreatedAtDesc(user.getId())
                    .map(token -> token.getCreatedAt().isAfter(
                            Instant.now().minusSeconds(RESEND_COOLDOWN_SECONDS)))
                    .orElse(false);
            if (!inCooldown) {
                issueVerificationCode(user);
            }
        });
    }

    private boolean isDailyCapReached(User user) {
        long issued = verificationTokenRepository.countByUserIdAndCreatedAtAfter(
                user.getId(), Instant.now().minus(Duration.ofHours(24)));
        return issued >= maxCodesPerDay;
    }

    @Override
    public void issueVerificationCode(User user) {
        if (isDailyCapReached(user)) {
            log.warn("Verification code cap reached for userId={}", user.getId());
            return;
        }

        verificationTokenRepository.supersedeActive(user.getId(), Instant.now());
        String code = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
        String tokenHash = verificationCodeHasher.hash(user.getId(), code);
        Instant expiresAt = Instant.now().plus(Duration.ofMinutes(codeExpirationMinutes));

        VerificationToken token = VerificationToken.builder()
                .tokenHash(tokenHash)
                .user(user)
                .expiresAt(expiresAt)
                .build();
        verificationTokenRepository.save(token);
        eventPublisher.publishEvent(new VerificationEmailEvent(
                user.getEmail(), user.getUsername(), code, LocaleContextHolder.getLocale(), expiresAt));
    }


    private String message() {
        return messageSource.getMessage("verification.code.invalid", null, LocaleContextHolder.getLocale());
    }
}
