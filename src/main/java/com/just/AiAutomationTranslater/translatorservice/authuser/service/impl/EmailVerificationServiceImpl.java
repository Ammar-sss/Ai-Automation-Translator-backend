package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.ResendVerificationRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.VerifyEmailRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.PendingRegistration;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.VerificationToken;
import com.just.AiAutomationTranslater.translatorservice.authuser.event.VerificationEmailEvent;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.PendingRegistrationRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.RoleNames;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.repository.RoleRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.VerificationTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.EmailVerificationService;
import com.just.AiAutomationTranslater.translatorservice.common.EmailNormalizer;
import com.just.AiAutomationTranslater.translatorservice.authuser.security.VerificationCodeHasher;
import com.just.AiAutomationTranslater.translatorservice.exceptions.ConflictException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import org.hibernate.exception.ConstraintViolationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class EmailVerificationServiceImpl implements EmailVerificationService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final long RESEND_COOLDOWN_SECONDS = 60;

    private final UserRepository userRepository;
    private final PendingRegistrationRepository pendingRegistrationRepository;
    private final VerificationTokenRepository verificationTokenRepository;
    private final RoleRepository roleRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final VerificationCodeHasher verificationCodeHasher;
    private final MessageSource messageSource;

    @Value("${app.verification.code-expiration-minutes:3}")
    private long codeExpirationMinutes;

    @Value("${app.verification.max-attempts:5}")
    private int maxVerificationAttempts;

    @Value("${app.verification.max-codes-per-day:10}")
    private int maxCodesPerDay;

    @Override
    @Transactional(noRollbackFor = UnauthorizedAccessException.class)
    public void verifyEmail(VerifyEmailRequest request) {
        String normalizedEmail = EmailNormalizer.normalize(request.getEmail());
        PendingRegistration pendingRegistration = pendingRegistrationRepository.findByEmailForUpdate(normalizedEmail)
                .orElse(null);
        if (pendingRegistration != null) {
            verifyPendingRegistration(pendingRegistration, request.getCode());
            return;
        }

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

        user.setEmailVerified(true);
        userRepository.save(user);
    }

    private void verifyPendingRegistration(PendingRegistration pendingRegistration, String code) {
        if (pendingRegistration.isExpired()) {
            verificationTokenRepository.deleteByPendingRegistrationId(pendingRegistration.getId());
            pendingRegistrationRepository.delete(pendingRegistration);
            throw new UnauthorizedAccessException(message());
        }

        VerificationToken token = verificationTokenRepository
                .findTopByPendingRegistrationIdOrderByCreatedAtDesc(pendingRegistration.getId())
                .orElseThrow(() -> new UnauthorizedAccessException(message()));
        if (token.isUsed() || token.isExpired()) {
            throw new UnauthorizedAccessException(message());
        }
        if (verificationTokenRepository.incrementAttempts(token.getId(), maxVerificationAttempts) == 0) {
            throw new UnauthorizedAccessException(message());
        }

        String candidateHash = verificationCodeHasher.hashPendingRegistration(pendingRegistration.getId(), code);
        boolean matches = MessageDigest.isEqual(
                candidateHash.getBytes(StandardCharsets.UTF_8),
                token.getTokenHash().getBytes(StandardCharsets.UTF_8));
        if (!matches) {
            throw new UnauthorizedAccessException(message());
        }
        if (verificationTokenRepository.markUsed(token.getId(), Instant.now()) == 0) {
            throw new UnauthorizedAccessException(message());
        }
        if (userRepository.existsByEmail(pendingRegistration.getEmail())) {
            throw new ConflictException(message("auth.email.already.registered"));
        }

        Role userRole = roleRepository.findByRoleName(RoleNames.USER)
                .orElseThrow(() -> new NotFoundException(message("auth.default.role.not.found")));
        User user = User.builder()
                .username(pendingRegistration.getUsername())
                .email(pendingRegistration.getEmail())
                .password(pendingRegistration.getPasswordHash())
                .roles(new HashSet<>(Set.of(userRole)))
                .enabled(true)
                .emailVerified(true)
                .failedAttempts(0)
                .build();
        try {
            userRepository.saveAndFlush(user);
        } catch (org.springframework.dao.DataIntegrityViolationException exception) {
            if (isEmailUniquenessViolation(exception)) {
                throw new ConflictException(message("auth.email.already.registered"));
            }
            throw exception;
        }

        verificationTokenRepository.deleteByPendingRegistrationId(pendingRegistration.getId());
        pendingRegistrationRepository.delete(pendingRegistration);
    }

    private boolean isEmailUniquenessViolation(
            org.springframework.dao.DataIntegrityViolationException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && "uc_users_email".equals(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void resendVerification(ResendVerificationRequest request) {
        String normalizedEmail = EmailNormalizer.normalize(request.getEmail());
        if (normalizedEmail == null) {
            return;
        }

        PendingRegistration pendingRegistration = pendingRegistrationRepository
                .findByEmailForUpdate(normalizedEmail)
                .orElse(null);
        if (pendingRegistration != null) {
            if (!pendingRegistration.isExpired()) {
                boolean inCooldown = verificationTokenRepository
                        .findTopByPendingRegistrationIdOrderByCreatedAtDesc(pendingRegistration.getId())
                        .map(token -> token.getCreatedAt().isAfter(
                                Instant.now().minusSeconds(RESEND_COOLDOWN_SECONDS)))
                        .orElse(false);
                if (!inCooldown) {
                    issueVerificationCode(pendingRegistration);
                }
            }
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

    private boolean isDailyCapReached(PendingRegistration pendingRegistration) {
        long issued = verificationTokenRepository.countByPendingRegistrationIdAndCreatedAtAfter(
                pendingRegistration.getId(), Instant.now().minus(Duration.ofHours(24)));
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

    @Override
    public void issueVerificationCode(PendingRegistration pendingRegistration) {
        if (isDailyCapReached(pendingRegistration)) {
            log.warn("Verification code cap reached for pending registration");
            return;
        }

        verificationTokenRepository.supersedeActiveForPendingRegistration(
                pendingRegistration.getId(), Instant.now());
        String code = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
        String tokenHash = verificationCodeHasher.hashPendingRegistration(pendingRegistration.getId(), code);
        Instant expiresAt = Instant.now().plus(Duration.ofMinutes(codeExpirationMinutes));

        VerificationToken token = VerificationToken.builder()
                .tokenHash(tokenHash)
                .pendingRegistration(pendingRegistration)
                .expiresAt(expiresAt)
                .build();
        verificationTokenRepository.save(token);
        eventPublisher.publishEvent(new VerificationEmailEvent(
                pendingRegistration.getEmail(), pendingRegistration.getUsername(), code,
                LocaleContextHolder.getLocale(), expiresAt));
    }


    private String message() {
        return messageSource.getMessage("verification.code.invalid", null, LocaleContextHolder.getLocale());
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }
}
