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
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.context.IContext;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;

import java.time.Instant;
import java.util.Locale;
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
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        emailService = new EmailService(mailSender, templateEngine, messageSource);
        ReflectionTestUtils.setField(emailService, "fromAddress", "no-reply@example.com");
    }

    @Test
    void sendVerificationEmail_rendersTemplateAndSendsHtmlMessage() throws Exception {
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        String htmlContent = "<p>Your code is 123456</p>";
        given(mailSender.createMimeMessage()).willReturn(message);
        given(templateEngine.process(eq("email/verify-email"), any(IContext.class))).willReturn(htmlContent);

        Instant expiresAt = Instant.now().plusSeconds(300);
        emailService.sendVerificationEmail("user@example.com", "test-user", "123456", Locale.ENGLISH, expiresAt);

        ArgumentCaptor<IContext> contextCaptor = ArgumentCaptor.forClass(IContext.class);
        verify(templateEngine).process(eq("email/verify-email"), contextCaptor.capture());
        assertThat(contextCaptor.getValue().getVariable("username")).isEqualTo("test-user");
        assertThat(contextCaptor.getValue().getVariable("code")).isEqualTo("123456");
        assertThat(contextCaptor.getValue().getVariable("expirationMinutes")).isEqualTo(5L);
        assertThat(contextCaptor.getValue().getLocale()).isEqualTo(Locale.ENGLISH);
        assertThat(message.getFrom()[0].toString()).isEqualTo("no-reply@example.com");
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo("user@example.com");
        assertThat(message.getSubject()).isEqualTo("Your verification code");
        message.saveChanges();
        assertThat(message.getContent()).isEqualTo(htmlContent);
        assertThat(message.getContentType()).startsWith("text/html");
        verify(mailSender).send(message);
    }

    @Test
    void sendVerificationEmail_usesRequestedLocaleForSubjectAndTemplate() throws Exception {
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        given(mailSender.createMimeMessage()).willReturn(message);
        given(templateEngine.process(eq("email/verify-email"), any(IContext.class))).willReturn("<p>Code</p>");

        emailService.sendVerificationEmail("user@example.com", "test-user", "123456",
                Locale.forLanguageTag("ar"), Instant.now().plusSeconds(300));

        ArgumentCaptor<IContext> contextCaptor = ArgumentCaptor.forClass(IContext.class);
        verify(templateEngine).process(eq("email/verify-email"), contextCaptor.capture());
        assertThat(contextCaptor.getValue().getLocale()).isEqualTo(Locale.forLanguageTag("ar"));
        assertThat(message.getSubject()).isEqualTo("رمز التحقق من بريدك الإلكتروني");
    }

    @Test
    void sendVerificationEmail_whenMessageCannotBeBuilt_throwsMailPreparationException() throws Exception {
        MimeMessage message = mock(MimeMessage.class);
        given(mailSender.createMimeMessage()).willReturn(message);
        given(templateEngine.process(eq("email/verify-email"), any(IContext.class))).willReturn("<p>Code</p>");
        doThrow(new MessagingException("Could not set sender address"))
                .when(message).setFrom(any(Address.class));

        assertThatThrownBy(() -> emailService.sendVerificationEmail(
                "user@example.com", "test-user", "123456", Locale.ENGLISH, Instant.now().plusSeconds(300)))
                .isInstanceOf(MailPreparationException.class)
                .hasMessage("Could not build verification email");

        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void emailTemplatesRenderLocalizedLanguageAttributes() {
        SpringTemplateEngine renderingEngine = new SpringTemplateEngine();
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        renderingEngine.setTemplateResolver(resolver);
        ResourceBundleMessageSource templateMessages = new ResourceBundleMessageSource();
        templateMessages.setBasename("languages.messages");
        templateMessages.setDefaultEncoding("UTF-8");
        renderingEngine.setTemplateEngineMessageSource(templateMessages);

        Context context = new Context(Locale.forLanguageTag("ar"));
        context.setVariable("username", "test-user");
        context.setVariable("code", "123456");
        context.setVariable("expirationMinutes", 5L);

        String verificationHtml = renderingEngine.process("email/verify-email", context);
        String passwordResetHtml = renderingEngine.process("email/password-reset", context);

        assertThat(verificationHtml).contains("lang=\"ar\"");
        assertThat(passwordResetHtml).contains("lang=\"ar\"");
        assertThat(verificationHtml).doesNotContain("xml:lang");
        assertThat(passwordResetHtml).doesNotContain("xmllang", "xml:lang");
    }
}