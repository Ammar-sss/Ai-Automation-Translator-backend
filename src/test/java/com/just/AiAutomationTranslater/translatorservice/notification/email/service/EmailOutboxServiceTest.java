package com.just.AiAutomationTranslater.translatorservice.notification.email.service;

import com.just.AiAutomationTranslater.translatorservice.authuser.event.VerificationEmailEvent;
import com.just.AiAutomationTranslater.translatorservice.notification.email.entity.EmailOutboxMessage;
import com.just.AiAutomationTranslater.translatorservice.notification.email.entity.EmailOutboxStatus;
import com.just.AiAutomationTranslater.translatorservice.notification.email.entity.EmailOutboxType;
import com.just.AiAutomationTranslater.translatorservice.notification.email.repository.EmailOutboxRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmailOutboxServiceTest {

    @Mock
    private EmailOutboxRepository repository;

    @Mock
    private EmailCodeCipher codeCipher;

    @InjectMocks
    private EmailOutboxService emailOutboxService;

    @Test
    void enqueueVerification_encryptsTheCodeAndCreatesPendingMessage() {
        VerificationEmailEvent event = new VerificationEmailEvent(
                "user@example.com", "test-user", "482913", Locale.ENGLISH, Instant.now().plusSeconds(180));
        when(codeCipher.encrypt(event.code())).thenReturn("encrypted-code");

        emailOutboxService.enqueueVerification(event);

        ArgumentCaptor<EmailOutboxMessage> messageCaptor = ArgumentCaptor.forClass(EmailOutboxMessage.class);
        verify(repository).save(messageCaptor.capture());
        EmailOutboxMessage message = messageCaptor.getValue();
        assertThat(message.getType()).isEqualTo(EmailOutboxType.VERIFICATION);
        assertThat(message.getRecipientEmail()).isEqualTo(event.email());
        assertThat(message.getEncryptedCode()).isEqualTo("encrypted-code");
        assertThat(message.getStatus()).isEqualTo(EmailOutboxStatus.PENDING);
        assertThat(message.getExpiresAt()).isEqualTo(event.expiresAt());
    }

    @Test
    void claimNext_marksTheMessageInProgressBeforeReturningIt() {
        EmailOutboxMessage message = new EmailOutboxMessage(
                EmailOutboxType.VERIFICATION, "user@example.com", "test-user", "encrypted-code",
                Locale.ENGLISH.toLanguageTag(), null, Instant.now().plusSeconds(180), Instant.now());
        when(repository.findNextForDelivery(any(), any())).thenReturn(Optional.of(message));

        var claimed = emailOutboxService.claimNext().orElseThrow();

        assertThat(message.getStatus()).isEqualTo(EmailOutboxStatus.IN_PROGRESS);
        assertThat(claimed.attemptCount()).isEqualTo(1);
        assertThat(claimed.encryptedCode()).isEqualTo("encrypted-code");
    }

    @Test
    void retry_persistsPendingStateInsteadOfSleeping() {
        EmailOutboxMessage message = new EmailOutboxMessage(
                EmailOutboxType.VERIFICATION, "user@example.com", "test-user", "encrypted-code",
                Locale.ENGLISH.toLanguageTag(), null, Instant.now().plusSeconds(180), Instant.now());
        message.claim(Instant.now());
        when(repository.findById(1L)).thenReturn(Optional.of(message));

        emailOutboxService.retry(1L, "delivery_error");

        assertThat(message.getStatus()).isEqualTo(EmailOutboxStatus.PENDING);
        assertThat(message.getNextAttemptAt()).isAfter(Instant.now());
        assertThat(message.getLastFailure()).isEqualTo("delivery_error");
    }
}