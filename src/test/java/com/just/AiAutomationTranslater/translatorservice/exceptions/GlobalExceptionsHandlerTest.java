package com.just.AiAutomationTranslater.translatorservice.exceptions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiErrorResponseFactory;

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

    private final GlobalExceptionsHandler handler = createHandler();

    private static GlobalExceptionsHandler createHandler() {
        ResourceBundleMessageSource messages = messageSource();
        return new GlobalExceptionsHandler(messages, new ApiErrorResponseFactory(new ObjectMapper(), messages));
    }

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
    void illegalArgumentIsTreatedAsUnexpectedServerError() {
        var response = handler.handleAllUnknownExceptions(new IllegalArgumentException("internal bug"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getMessage())
                .isEqualTo("An unexpected error occurred. Please try again later.");
    }

    @Test
    void dailyQuotaExceededReturnsRetryableTooManyRequestsResponse() {
        var response = handler.handleApiException(new DailyQuotaExceededException(60_000));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("60");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getStatusCode()).isEqualTo(429);
        assertThat(response.getBody().getMessage()).isEqualTo("Daily limit reached. Please try again later.");
    }

    @Test
    void dailyQuotaExceededUsesRequestLocale() {
        LocaleContextHolder.setLocale(Locale.forLanguageTag("ar"));

        var response = handler.handleApiException(new DailyQuotaExceededException(60_000));

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getMessage()).isEqualTo("تم بلوغ الحد اليومي. يرجى المحاولة مرة أخرى لاحقًا.");
    }

    @Test
    void rateLimiterUnavailableReturnsRetryableServiceUnavailableResponse() {
        var response = handler.handleApiException(
                new RateLimitUnavailableException(new IllegalStateException("redis offline")));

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
                .isEqualTo("Service temporarily unavailable. Please retry.");
    }

    @Test
    void databaseConstraintViolationReturnsConflictWithoutLeakingDetails() {
        var response = handler.handleConstraintViolation(
                new org.hibernate.exception.ConstraintViolationException("private constraint", null, "users_email"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getMessage()).isEqualTo("Data conflicts with an existing record.");
    }

    @Test
    void duplicateRegistrationReturnsConflictWithHelpfulMessage() {
        var response = handler.handleApiException(new ConflictException(
                "This email address is already registered. Please log in or reset your password."));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getMessage())
                .isEqualTo("This email address is already registered. Please log in or reset your password.");
    }

    @Test
    void existingSocialEmailConflictReturnsStableAccountLinkRequiredCode() {
        var response = handler.handleApiException(new AccountLinkRequiredException(
                "This email belongs to an existing account. Sign in to that account, then link this provider."));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getErrorCode()).isEqualTo("ACCOUNT_LINK_REQUIRED");
        assertThat(response.getBody().getMessage())
                .isEqualTo("This email belongs to an existing account. Sign in to that account, then link this provider.");
        assertThat(response.getBody().getData()).isNull();
    }
}
