package com.just.AiAutomationTranslater.translatorservice.notification.email.service;

import com.just.AiAutomationTranslater.translatorservice.authuser.event.PasswordResetEmailEvent;
import com.just.AiAutomationTranslater.translatorservice.authuser.event.VerificationEmailEvent;
import com.just.AiAutomationTranslater.translatorservice.notification.email.entity.EmailOutboxMessage;
import com.just.AiAutomationTranslater.translatorservice.notification.email.entity.EmailOutboxStatus;
import com.just.AiAutomationTranslater.translatorservice.notification.email.entity.EmailOutboxType;
import com.just.AiAutomationTranslater.translatorservice.notification.email.repository.EmailOutboxRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class EmailOutboxService {

    private static final Duration DELIVERY_LEASE = Duration.ofMinutes(2);

    private final EmailOutboxRepository repository;
    private final EmailCodeCipher codeCipher;

    @Transactional
    public void enqueueVerification(VerificationEmailEvent event) {
        enqueue(EmailOutboxType.VERIFICATION, event.email(), event.username(), event.code(),
                event.locale(), null, event.expiresAt());
    }

    @Transactional
    public void enqueuePasswordReset(PasswordResetEmailEvent event) {
        enqueue(EmailOutboxType.PASSWORD_RESET, event.email(), event.username(), event.code(),
                event.locale(), event.expirationMinutes(), event.expiresAt());
    }

    @Transactional
    public Optional<ClaimedEmail> claimNext() {
        Instant now = Instant.now();
        return repository.findNextForDelivery(now, now.minus(DELIVERY_LEASE))
                .map(message -> {
                    message.claim(now);
                    return new ClaimedEmail(
                            message.getId(), message.getType(), message.getRecipientEmail(), message.getUsername(),
                            message.getEncryptedCode(), message.getLocaleTag(), message.getExpirationMinutes(),
                            message.getExpiresAt(), message.getAttemptCount());
                });
    }

    @Transactional
    public void markSent(Long id) {
        repository.findById(id).ifPresent(message -> message.markSent(Instant.now()));
    }

    @Transactional
    public void retry(Long id, String reason) {
        repository.findById(id).ifPresent(message -> {
            long delaySeconds = Math.min(300, 1L << Math.min(message.getAttemptCount() - 1, 8));
            message.scheduleRetry(Instant.now().plusSeconds(delaySeconds), reason);
        });
    }

    @Transactional
    public void markFailed(Long id, String reason) {
        repository.findById(id).ifPresent(message -> message.markFailed(Instant.now(), reason));
    }

    @Transactional
    public int deleteTerminalBefore(Instant cutoff) {
        return repository.deleteTerminalBefore(EmailOutboxStatus.SENT, EmailOutboxStatus.FAILED, cutoff);
    }

    private void enqueue(
            EmailOutboxType type,
            String email,
            String username,
            String code,
            Locale locale,
            Long expirationMinutes,
            Instant expiresAt) {
        Instant now = Instant.now();
        repository.save(new EmailOutboxMessage(
                type,
                email,
                username,
                codeCipher.encrypt(code),
                locale == null ? Locale.ENGLISH.toLanguageTag() : locale.toLanguageTag(),
                expirationMinutes,
                expiresAt,
                now));
    }

    public record ClaimedEmail(
            Long id,
            EmailOutboxType type,
            String email,
            String username,
            String encryptedCode,
            String localeTag,
            Long expirationMinutes,
            Instant expiresAt,
            int attemptCount) {
    }
}