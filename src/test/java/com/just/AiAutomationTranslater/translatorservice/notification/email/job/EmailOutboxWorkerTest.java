package com.just.AiAutomationTranslater.translatorservice.notification.email.job;

import com.just.AiAutomationTranslater.translatorservice.notification.email.entity.EmailOutboxType;
import com.just.AiAutomationTranslater.translatorservice.notification.email.service.EmailCodeCipher;
import com.just.AiAutomationTranslater.translatorservice.notification.email.service.EmailOutboxService;
import com.just.AiAutomationTranslater.translatorservice.notification.email.service.EmailOutboxService.ClaimedEmail;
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
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmailOutboxWorkerTest {

    @Mock
    private EmailOutboxService outboxService;

    @Mock
    private EmailService emailService;

    @Mock
    private EmailCodeCipher codeCipher;

    private ThreadPoolTaskExecutor mailExecutor;
    private SimpleMeterRegistry meterRegistry;
    private EmailOutboxWorker worker;

    @BeforeEach
    void setUp() {
        mailExecutor = new ThreadPoolTaskExecutor();
        mailExecutor.setCorePoolSize(4);
        mailExecutor.setMaxPoolSize(4);
        mailExecutor.setQueueCapacity(0);
        mailExecutor.initialize();
        meterRegistry = new SimpleMeterRegistry();
        worker = new EmailOutboxWorker(mailExecutor, outboxService, emailService, codeCipher, meterRegistry);
    }

    @AfterEach
    void tearDown() {
        mailExecutor.shutdown();
        meterRegistry.close();
    }

    @Test
    void deliverNext_sendsClaimedMessageAndMarksItSent() {
        ClaimedEmail message = claimedEmail(Instant.now().plusSeconds(180));
        when(outboxService.claimNext()).thenReturn(Optional.of(message));
        when(codeCipher.decrypt(message.encryptedCode())).thenReturn("482913");

        worker.deliverNext();

        verify(emailService).sendVerificationEmail(
                message.email(), message.username(), "482913", Locale.ENGLISH, message.expiresAt());
        verify(outboxService).markSent(message.id());
        assertThat(counter("sent")).isEqualTo(1);
    }

    @Test
    void deliverNext_schedulesTransientFailureWithoutBlockingForBackoff() {
        ClaimedEmail message = claimedEmail(Instant.now().plusSeconds(180));
        when(outboxService.claimNext()).thenReturn(Optional.of(message));
        when(codeCipher.decrypt(message.encryptedCode())).thenReturn("482913");
        doThrow(new MailSendException("Temporary connection failure"))
                .when(emailService).sendVerificationEmail(
                        message.email(), message.username(), "482913", Locale.ENGLISH, message.expiresAt());

        worker.deliverNext();

        verify(outboxService).retry(message.id(), "delivery_error");
        verify(outboxService, never()).markFailed(message.id(), "delivery_error");
        assertThat(counter("retry_scheduled")).isEqualTo(1);
    }

    @Test
    void deliverNext_schedulesAuthenticationFailureForRetryUntilCodeExpires() {
        ClaimedEmail message = claimedEmail(Instant.now().plusSeconds(180));
        when(outboxService.claimNext()).thenReturn(Optional.of(message));
        when(codeCipher.decrypt(message.encryptedCode())).thenReturn("482913");
        doThrow(new MailAuthenticationException("Temporary authentication outage"))
                .when(emailService).sendVerificationEmail(
                        message.email(), message.username(), "482913", Locale.ENGLISH, message.expiresAt());

        worker.deliverNext();

        verify(outboxService).retry(message.id(), "auth_failed");
        assertThat(counter("retry_scheduled")).isEqualTo(1);
    }

    @Test
    void deliverNext_doesNotSendAnExpiredCode() {
        ClaimedEmail message = claimedEmail(Instant.now().minusSeconds(1));
        when(outboxService.claimNext()).thenReturn(Optional.of(message));

        worker.deliverNext();

        verify(outboxService).markFailed(message.id(), "expired");
        verify(emailService, never()).sendVerificationEmail(
                message.email(), message.username(), "482913", Locale.ENGLISH, message.expiresAt());
    }

    private ClaimedEmail claimedEmail(Instant expiresAt) {
        return new ClaimedEmail(1L, EmailOutboxType.VERIFICATION, "user@example.com", "test-user",
                "encrypted-code", Locale.ENGLISH.toLanguageTag(), null, expiresAt, 1);
    }

    private double counter(String result) {
        return meterRegistry.get("notification.email")
                .tag("purpose", "verification")
                .tag("result", result)
                .counter()
                .count();
    }
}