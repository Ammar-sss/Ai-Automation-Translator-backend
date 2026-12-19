package com.just.AiAutomationTranslater.translatorservice.notification.listener;

import com.just.AiAutomationTranslater.translatorservice.authuser.event.VerificationEmailEvent;
import com.just.AiAutomationTranslater.translatorservice.notification.email.service.EmailService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class VerificationEmailListenerTest {

    @Mock
    private EmailService emailService;

    private SimpleMeterRegistry meterRegistry;
    private VerificationEmailListener listener;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        listener = new VerificationEmailListener(emailService, meterRegistry);
    }

    @AfterEach
    void tearDown() {
        meterRegistry.close();
    }

    @Test
    void onVerificationEmailRequested_whenEmailIsSent_incrementsSentCounter() {
        VerificationEmailEvent event = verificationEmailEvent();

        listener.onVerificationEmailRequested(event);

        verify(emailService).sendVerificationEmail(event.email(), event.username(), event.code(), event.locale());
        assertThat(counter("sent")).isEqualTo(1);
    }

    @Test
    void onVerificationEmailRequested_whenAuthenticationFails_doesNotRetry() {
        VerificationEmailEvent event = verificationEmailEvent();
        doThrow(new MailAuthenticationException("Invalid credentials"))
                .when(emailService).sendVerificationEmail(event.email(), event.username(), event.code(), event.locale());

        listener.onVerificationEmailRequested(event);

        verify(emailService).sendVerificationEmail(event.email(), event.username(), event.code(), event.locale());
        assertThat(counter("auth_failed")).isEqualTo(1);
    }

    @Test
    void onVerificationEmailRequested_whenUnexpectedErrorOccurs_doesNotRetry() {
        VerificationEmailEvent event = verificationEmailEvent();
        doThrow(new IllegalStateException("Template failed"))
                .when(emailService).sendVerificationEmail(event.email(), event.username(), event.code(), event.locale());

        listener.onVerificationEmailRequested(event);

        verify(emailService).sendVerificationEmail(event.email(), event.username(), event.code(), event.locale());
        assertThat(counter("error")).isEqualTo(1);
    }

    @Test
    void onVerificationEmailRequested_whenTransientFailureRecovers_retriesAndCountsSent() {
        VerificationEmailEvent event = verificationEmailEvent();
        doThrow(new MailSendException("Temporary connection failure"))
                .doNothing()
                .when(emailService).sendVerificationEmail(event.email(), event.username(), event.code(), event.locale());

        listener.onVerificationEmailRequested(event);

        verify(emailService, times(2)).sendVerificationEmail(
                event.email(), event.username(), event.code(), event.locale());
        assertThat(counter("sent")).isEqualTo(1);
    }

    @Test
    void onVerificationEmailRequested_whenTransientFailuresAreExhausted_recordsFailure() {
        VerificationEmailEvent event = verificationEmailEvent();
        doThrow(new MailSendException("Temporary connection failure"))
                .when(emailService).sendVerificationEmail(event.email(), event.username(), event.code(), event.locale());

        listener.onVerificationEmailRequested(event);

        verify(emailService, times(3)).sendVerificationEmail(
                event.email(), event.username(), event.code(), event.locale());
        assertThat(counter("retries_exhausted")).isEqualTo(1);
    }

    private VerificationEmailEvent verificationEmailEvent() {
        return new VerificationEmailEvent("user@example.com", "test-user", "123456", Locale.forLanguageTag("ar"));
    }

    private double counter(String result) {
        return meterRegistry.get("auth.verification_email")
                .tag("result", result)
                .counter()
                .count();
    }
}