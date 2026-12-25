package com.just.AiAutomationTranslater.translatorservice.notification.email.listener;

import com.just.AiAutomationTranslater.translatorservice.authuser.event.VerificationEmailEvent;
import com.just.AiAutomationTranslater.translatorservice.notification.email.service.EmailOutboxService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Locale;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class VerificationEmailListenerTest {

    @Mock
    private EmailOutboxService emailOutboxService;
    private VerificationEmailListener listener;

    @BeforeEach
    void setUp() {
        listener = new VerificationEmailListener(emailOutboxService);
    }

    @Test
    void onVerificationEmailRequested_persistsRequestInOutbox() {
        VerificationEmailEvent event = verificationEmailEvent();

        listener.onVerificationEmailRequested(event);

        verify(emailOutboxService).enqueueVerification(event);
    }

    private VerificationEmailEvent verificationEmailEvent() {
        return new VerificationEmailEvent("user@example.com", "test-user", "123456", Locale.forLanguageTag("ar"));
    }
}