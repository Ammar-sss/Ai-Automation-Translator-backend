package com.just.AiAutomationTranslater.translatorservice.notification.email.listener;

import com.just.AiAutomationTranslater.translatorservice.authuser.event.VerificationEmailEvent;
import com.just.AiAutomationTranslater.translatorservice.notification.email.service.EmailOutboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class VerificationEmailListener {

    private final EmailOutboxService emailOutboxService;

    @EventListener
    public void onVerificationEmailRequested(VerificationEmailEvent event) {
        emailOutboxService.enqueueVerification(event);
    }
}