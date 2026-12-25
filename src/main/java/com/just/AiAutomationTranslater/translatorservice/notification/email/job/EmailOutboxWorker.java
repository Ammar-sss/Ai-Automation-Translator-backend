package com.just.AiAutomationTranslater.translatorservice.notification.email.job;

import com.just.AiAutomationTranslater.translatorservice.common.LogMasking;
import com.just.AiAutomationTranslater.translatorservice.notification.email.entity.EmailOutboxType;
import com.just.AiAutomationTranslater.translatorservice.notification.email.service.EmailCodeCipher;
import com.just.AiAutomationTranslater.translatorservice.notification.email.service.EmailOutboxService;
import com.just.AiAutomationTranslater.translatorservice.notification.email.service.EmailOutboxService.ClaimedEmail;
import com.just.AiAutomationTranslater.translatorservice.notification.email.service.EmailService;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

@Component
@Slf4j
public class EmailOutboxWorker {

    private static final Duration TERMINAL_RETENTION = Duration.ofDays(30);

    private final ThreadPoolTaskExecutor mailExecutor;
    private final EmailOutboxService outboxService;
    private final EmailService emailService;
    private final EmailCodeCipher codeCipher;
    private final MeterRegistry meterRegistry;

    public EmailOutboxWorker(
            @Qualifier("mailExecutor") ThreadPoolTaskExecutor mailExecutor,
            EmailOutboxService outboxService,
            EmailService emailService,
            EmailCodeCipher codeCipher,
            MeterRegistry meterRegistry) {
        this.mailExecutor = mailExecutor;
        this.outboxService = outboxService;
        this.emailService = emailService;
        this.codeCipher = codeCipher;
        this.meterRegistry = meterRegistry;
    }

    @Scheduled(fixedDelayString = "${app.email.outbox.poll-interval-ms:500}")
    public void dispatch() {
        if (mailExecutor.getActiveCount() >= mailExecutor.getMaxPoolSize()) {
            return;
        }
        try {
            mailExecutor.execute(this::deliverNext);
        } catch (TaskRejectedException ex) {
            incrementMetric("outbox", "worker_busy");
        }
    }

    @Scheduled(cron = "0 30 3 * * *")
    public void cleanupTerminalMessages() {
        int deleted = outboxService.deleteTerminalBefore(Instant.now().minus(TERMINAL_RETENTION));
        if (deleted > 0) {
            log.info("Removed {} terminal email outbox messages", deleted);
        }
    }

    void deliverNext() {
        Optional<ClaimedEmail> claimed = outboxService.claimNext();
        if (claimed.isEmpty()) {
            return;
        }

        ClaimedEmail message = claimed.get();
        if (message.expiresAt() != null && !Instant.now().isBefore(message.expiresAt())) {
            outboxService.markFailed(message.id(), "expired");
            incrementMetric(message.type(), "expired");
            log.info("Expired {} email for {} before delivery",
                    message.type(), LogMasking.maskEmail(message.email()));
            return;
        }

        try {
            String code = codeCipher.decrypt(message.encryptedCode());
            Locale locale = Locale.forLanguageTag(message.localeTag());
            if (message.type() == EmailOutboxType.VERIFICATION) {
                emailService.sendVerificationEmail(
                        message.email(), message.username(), code, locale, message.expiresAt());
            } else {
                emailService.sendPasswordResetEmail(
                        message.email(), message.username(), code, locale, message.expirationMinutes());
            }
            outboxService.markSent(message.id());
            incrementMetric(message.type(), "sent");
            log.info("{} email sent to {} (attempt {})",
                    message.type(), LogMasking.maskEmail(message.email()), message.attemptCount());
        } catch (MailAuthenticationException ex) {
            scheduleRetry(message, "auth_failed", "authentication");
        } catch (Exception ex) {
            scheduleRetry(message, "delivery_error", ex.getClass().getSimpleName());
        }
    }

    private void scheduleRetry(ClaimedEmail message, String reason, String failure) {
        outboxService.retry(message.id(), reason);
        incrementMetric(message.type(), "retry_scheduled");
        log.warn("{} email to {} failed on attempt {} ({}); retry scheduled",
                message.type(), LogMasking.maskEmail(message.email()), message.attemptCount(), failure);
    }

    private void incrementMetric(EmailOutboxType type, String result) {
        incrementMetric(type.name().toLowerCase(Locale.ROOT), result);
    }

    private void incrementMetric(String purpose, String result) {
        meterRegistry.counter("notification.email", "purpose", purpose, "result", result).increment();
    }
}