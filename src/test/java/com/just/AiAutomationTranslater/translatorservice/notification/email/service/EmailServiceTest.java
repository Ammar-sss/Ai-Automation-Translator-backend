package com.just.AiAutomationTranslater.translatorservice.notification.email.service;

import jakarta.mail.Address;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.IContext;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;

@ExtendWith(MockitoExtension.class)
class EmailServiceTest {

    @Mock
    private JavaMailSender mailSender;

    @Mock
    private TemplateEngine templateEngine;

    private EmailService emailService;

    @BeforeEach
    void setUp() {
        emailService = new EmailService(mailSender, templateEngine);
        ReflectionTestUtils.setField(emailService, "fromAddress", "no-reply@example.com");
        ReflectionTestUtils.setField(emailService, "expirationMinutes", 5L);
    }

    @Test
    void sendVerificationEmail_rendersTemplateAndSendsHtmlMessage() throws Exception {
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        String htmlContent = "<p>Your code is 123456</p>";
        given(mailSender.createMimeMessage()).willReturn(message);
        given(templateEngine.process(eq("email/verify-email"), any(IContext.class))).willReturn(htmlContent);

        emailService.sendVerificationEmail("user@example.com", "test-user", "123456");

        ArgumentCaptor<IContext> contextCaptor = ArgumentCaptor.forClass(IContext.class);
        verify(templateEngine).process(eq("email/verify-email"), contextCaptor.capture());
        assertThat(contextCaptor.getValue().getVariable("username")).isEqualTo("test-user");
        assertThat(contextCaptor.getValue().getVariable("code")).isEqualTo("123456");
        assertThat(contextCaptor.getValue().getVariable("expirationMinutes")).isEqualTo(5L);
        assertThat(message.getFrom()[0].toString()).isEqualTo("no-reply@example.com");
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo("user@example.com");
        assertThat(message.getSubject()).isEqualTo("Your verification code");
        message.saveChanges();
        assertThat(message.getContent()).isEqualTo(htmlContent);
        assertThat(message.getContentType()).startsWith("text/html");
        verify(mailSender).send(message);
    }

    @Test
    void sendVerificationEmail_whenMessageCannotBeBuilt_throwsMailPreparationException() throws Exception {
        MimeMessage message = mock(MimeMessage.class);
        given(mailSender.createMimeMessage()).willReturn(message);
        given(templateEngine.process(eq("email/verify-email"), any(IContext.class))).willReturn("<p>Code</p>");
        doThrow(new MessagingException("Could not set sender address"))
                .when(message).setFrom(any(Address.class));

        assertThatThrownBy(() -> emailService.sendVerificationEmail("user@example.com", "test-user", "123456"))
                .isInstanceOf(MailPreparationException.class)
                .hasMessage("Could not build verification email");

        verify(mailSender, never()).send(any(MimeMessage.class));
    }
}