package com.just.AiAutomationTranslater.translatorservice.notification.email.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class EmailService {

    private final JavaMailSender mailSender;
    private final TemplateEngine templateEngine;
    private final MessageSource messageSource;

    @Value("${app.mail.from}")
    private String fromAddress;

    public void sendVerificationEmail(
            String toEmail, String username, String code, Locale locale, Instant expiresAt) {
        Context context = new Context(locale);
        context.setVariable("username", username);
        context.setVariable("code", code);
        context.setVariable("expirationMinutes", remainingMinutes(expiresAt));

        String htmlContent = templateEngine.process("email/verify-email", context);

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, StandardCharsets.UTF_8.name());
            helper.setFrom(fromAddress);
            helper.setTo(toEmail);
            helper.setSubject(messageSource.getMessage("email.verification.subject", null, locale));
            helper.setText(htmlContent, true);
            mailSender.send(message);
        } catch (MessagingException ex) {
            throw new MailPreparationException("Could not build verification email", ex);
        }
    }

    public void sendPasswordResetEmail(
            String toEmail, String username, String code, Locale locale, long resetExpirationMinutes) {
        Context context = new Context(locale);
        context.setVariable("username", username);
        context.setVariable("code", code);
        context.setVariable("expirationMinutes", resetExpirationMinutes);

        String htmlContent = templateEngine.process("email/password-reset", context);

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, StandardCharsets.UTF_8.name());
            helper.setFrom(fromAddress);
            helper.setTo(toEmail);
            helper.setSubject(messageSource.getMessage("email.password-reset.subject", null, locale));
            helper.setText(htmlContent, true);
            mailSender.send(message);
        } catch (MessagingException ex) {
            throw new MailPreparationException("Could not build password reset email", ex);
        }
    }

    private long remainingMinutes(Instant expiresAt) {
        if (expiresAt == null) {
            return 1;
        }
        long secondsRemaining = Duration.between(Instant.now(), expiresAt).getSeconds();
        return Math.max(1, (secondsRemaining + 59) / 60);
    }
}