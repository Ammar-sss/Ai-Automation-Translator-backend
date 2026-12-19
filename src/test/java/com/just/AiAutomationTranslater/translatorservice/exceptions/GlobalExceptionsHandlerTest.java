package com.just.AiAutomationTranslater.translatorservice.exceptions;

import com.just.AiAutomationTranslater.translatorservice.security.DailyQuotaExceededException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.CannotCreateTransactionException;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionsHandlerTest {

    private final GlobalExceptionsHandler handler = new GlobalExceptionsHandler(messageSource());

    private static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        return messageSource;
    }

    @BeforeEach
    void setDefaultLocale() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
    }

    @AfterEach
    void resetLocale() {
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    void accessDeniedResponseDoesNotExposeInternalExceptionMessage() {
        var response = handler.handleAccessDenied(
                new AccessDeniedException("internal authorization rule"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getMessage()).isEqualTo("Access denied");
    }

    @Test
    void accessDeniedResponseUsesRequestLocale() {
        LocaleContextHolder.setLocale(Locale.forLanguageTag("ar"));

        var response = handler.handleAccessDenied(new AccessDeniedException("internal authorization rule"));

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getMessage()).isEqualTo("تم رفض الوصول");
    }

    @Test
    void illegalArgumentResponseDoesNotExposeInternalMessage() {
        var response = handler.handleInvalidArgument();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getMessage()).isEqualTo("Invalid request");
    }

    @Test
    void dailyQuotaExceededReturnsRetryableTooManyRequestsResponse() {
        var response = handler.handleDailyQuotaExceeded(new DailyQuotaExceededException(60_000));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("60");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getStatusCode()).isEqualTo(429);
        assertThat(response.getBody().getMessage()).isEqualTo("Daily limit reached. Please try again later.");
    }

    @Test
    void dailyQuotaExceededUsesRequestLocale() {
        LocaleContextHolder.setLocale(Locale.forLanguageTag("ar"));

        var response = handler.handleDailyQuotaExceeded(new DailyQuotaExceededException(60_000));

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getMessage()).isEqualTo("تم بلوغ الحد اليومي. يرجى المحاولة مرة أخرى لاحقًا.");
    }

    @Test
    void rateLimiterUnavailableReturnsRetryableServiceUnavailableResponse() {
        var response = handler.handleRateLimitUnavailable();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("5");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getStatusCode()).isEqualTo(503);
        assertThat(response.getBody().getMessage()).isEqualTo("Request protection is temporarily unavailable.");
    }

    @Test
    void databaseUnavailableReturnsRetryableServiceUnavailableResponse() {
        var response = handler.handleDatabaseUnavailable(
                new CannotCreateTransactionException("connection pool exhausted"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("1");
        assertThat(response.getHeaders().getContentType()).isEqualTo(org.springframework.http.MediaType.APPLICATION_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getMessage())
                .isEqualTo("Database temporarily unavailable. Please try again.");
    }

    @Test
    void databaseConstraintViolationReturnsConflictWithoutLeakingDetails() {
        var response = handler.handleConstraintViolation(
                new org.hibernate.exception.ConstraintViolationException("private constraint", null, "users_email"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getMessage()).isEqualTo("Data conflicts with an existing record");
    }
}
