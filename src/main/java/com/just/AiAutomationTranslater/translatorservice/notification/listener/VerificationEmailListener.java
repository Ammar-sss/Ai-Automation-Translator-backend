package com.just.AiAutomationTranslater.translatorservice.notification.listener;

import com.just.AiAutomationTranslater.translatorservice.authuser.event.VerificationEmailEvent;
import com.just.AiAutomationTranslater.translatorservice.notification.email.service.EmailService;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
@Slf4j
public class VerificationEmailListener {

    private static final int MAX_ATTEMPTS = 3;
    private static final long[] BACKOFF_MS = {1_000, 3_000};

    private final EmailService emailService;
    private final MeterRegistry meterRegistry;

    @Async("mailExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onVerificationEmailRequested(VerificationEmailEvent event) {
        for (int attempt = 1; true; attempt++) {
            try {
                emailService.sendVerificationEmail(event.email(), event.username(), event.code(), event.locale());
                meterRegistry.counter("auth.verification_email", "result", "sent").increment();
                log.info("Verification email sent to {} (attempt {})", mask(event.email()), attempt);
                return;
            } catch (MailAuthenticationException ex) {
                // Credentials/config problem: retrying can't help, and someone must be told.
                fail(event, "auth_failed", ex);
                return;
            } catch (MailSendException ex) {
                // Transient (connection reset, timeout, 4xx): retry with backoff.
                if (attempt == MAX_ATTEMPTS) {
                    fail(event, "retries_exhausted", ex);
                    return;
                }
                log.warn("Send to {} failed (attempt {}/{}): {}",
                        mask(event.email()), attempt, MAX_ATTEMPTS, ex.getMessage());
                if (!pause(BACKOFF_MS[attempt - 1])) return;
            } catch (Exception ex) {
                // Template or message-building bug: deterministic, don't retry.
                fail(event, "error", ex);
                return;
            }
        }
    }

    private void fail(VerificationEmailEvent event, String reason, Exception ex) {
        meterRegistry.counter("auth.verification_email", "result", reason).increment();
        log.error("Verification email to {} failed: {}", mask(event.email()), reason, ex);
    }

    private boolean pause(long millis) {
        try {
            Thread.sleep(millis);
            return true;
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static String mask(String email) {
        int at = email.indexOf('@');
        return at <= 1 ? "***" : email.charAt(0) + "***" + email.substring(at);
    }
}