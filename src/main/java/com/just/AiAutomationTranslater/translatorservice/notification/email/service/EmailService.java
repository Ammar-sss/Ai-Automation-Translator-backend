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
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class EmailService {

    private final JavaMailSender mailSender;
    private final TemplateEngine templateEngine;
    private final MessageSource messageSource;

    @Value("${app.mail.from}")
    private String fromAddress;

    @Value("${app.verification.code-expiration-minutes}")
    private long expirationMinutes;

    public void sendVerificationEmail(String toEmail, String username, String code, Locale locale) {
        Context context = new Context(locale);
        context.setVariable("username", username);
        context.setVariable("code", code);
        context.setVariable("expirationMinutes", expirationMinutes);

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
}