package com.just.AiAutomationTranslater.translatorservice.exceptions;

import com.just.AiAutomationTranslater.translatorservice.common.web.ApiErrorResponseFactory;
import com.just.AiAutomationTranslater.translatorservice.common.web.Response;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionsHandler {

    private final MessageSource messageSource;
    private final ApiErrorResponseFactory errorResponses;

    public GlobalExceptionsHandler(MessageSource messageSource, ApiErrorResponseFactory errorResponses) {
        this.messageSource = messageSource;
        this.errorResponses = errorResponses;
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }

    private ResponseEntity<Response<Void>> buildResponseEntity(HttpStatus status, String message) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(errorResponses.fromMessage(status, message));
    }

    private ResponseEntity<Response<Void>> buildResponseEntity(
            HttpStatus status, String messageKey, Object[] arguments) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(errorResponses.fromKey(status, messageKey, arguments, LocaleContextHolder.getLocale()));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Response<Void>> handleAccessDenied(AccessDeniedException ignored) {
        return buildResponseEntity(HttpStatus.FORBIDDEN, message("error.access.denied"));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Response<Void>> handleMethodNotAllowed() {
        return buildResponseEntity(HttpStatus.METHOD_NOT_ALLOWED, message("error.method.not.allowed"));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Response<Void>> handleNoResource() {
        return buildResponseEntity(HttpStatus.NOT_FOUND, message("error.resource.not.found"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Response<Void>> handleAllUnknownExceptions(Exception ex) {
        if (ex instanceof ErrorResponse errorResponse) {
            return handleFrameworkError(errorResponse, ex);
        }

        log.error("Unexpected error", ex);

        return buildResponseEntity(HttpStatus.INTERNAL_SERVER_ERROR, message("error.unexpected"));
    }

    private ResponseEntity<Response<Void>> handleFrameworkError(ErrorResponse errorResponse, Exception ex) {
        HttpStatusCode status = errorResponse.getStatusCode();
        if (status.is5xxServerError()) {
            log.error("Framework error", ex);
        } else {
            log.warn("Request rejected: {}", ex.getMessage());
        }

        String messageKey = status.is5xxServerError() ? "error.unexpected" : "error.request.processing";
        Response<Void> body = errorResponses.fromKey(status, messageKey, LocaleContextHolder.getLocale());

        return ResponseEntity.status(status)
                .headers(errorResponse.getHeaders())   // e.g. Accept on 415
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }

    @ExceptionHandler({
            HandlerMethodValidationException.class,
            MissingServletRequestParameterException.class
    })
    public ResponseEntity<Response<Void>> handleBadRequestException(Exception ex) {
        log.warn("Bad request encountered: {}", ex.getMessage());
        return buildResponseEntity(HttpStatus.BAD_REQUEST, message("error.invalid.request"));
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Response<Void>> handleApiException(ApiException ex) {
        HttpStatus status = ex.getStatus();
        ResponseEntity.BodyBuilder response = ResponseEntity.status(status);
        if (ex instanceof DailyQuotaExceededException quotaExceeded) {
            long retryAfterSeconds = Math.max(1, (quotaExceeded.getRetryAfterMillis() + 999) / 1_000);
            response.header("Retry-After", Long.toString(retryAfterSeconds));
        } else if (ex instanceof RateLimitUnavailableException) {
            response.header("Retry-After", "5");
        }

        String localizedMessage = messageSource.getMessage(
                ex.getMessageKey(), null, ex.getMessage(), LocaleContextHolder.getLocale());
        if (ex instanceof AccountLinkRequiredException) {
            return response.contentType(MediaType.APPLICATION_JSON)
                    .body(errorResponses.fromCode(status, "ACCOUNT_LINK_REQUIRED", localizedMessage));
        }
        return response.contentType(MediaType.APPLICATION_JSON)
                .body(errorResponses.fromMessage(status, localizedMessage));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Response<Void>> handleValidationException(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> e.getField() + ": " + e.getDefaultMessage())
                .collect(Collectors.joining(", "));

        return buildResponseEntity(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Response<Void>> handleDataIntegrity(DataIntegrityViolationException ex) {
        log.warn("Data integrity violation; constraint={}", constraintName(ex));
        return buildResponseEntity(HttpStatus.CONFLICT, message("error.data.conflict"));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Response<Void>> handleConstraintViolation(ConstraintViolationException ex) {
        log.warn("Database constraint violation; constraint={}", constraintName(ex));
        return buildResponseEntity(HttpStatus.CONFLICT, message("error.data.conflict"));
    }

    private String constraintName(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && violation.getConstraintName() != null) {
                return violation.getConstraintName();
            }
        }
        return "unknown";
    }

    @ExceptionHandler({
            DataAccessResourceFailureException.class,
            CannotCreateTransactionException.class,
            QueryTimeoutException.class,
            jakarta.persistence.QueryTimeoutException.class
    })
    public ResponseEntity<Response<Void>> handleDatabaseUnavailable(Exception ex) {
        log.error("Database operation failed or timed out", ex);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header("Retry-After", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .body(errorResponses.fromKey(
                        HttpStatus.SERVICE_UNAVAILABLE, "error.service.unavailable", LocaleContextHolder.getLocale()));
    }


    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Response<Void>> handleUnreadableBody(HttpMessageNotReadableException ex) {
        log.warn("Unreadable request body: {}", ex.getMessage());
        return buildResponseEntity(HttpStatus.BAD_REQUEST, message("error.request.body.invalid"));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Response<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        log.warn("Invalid value for parameter '{}': {}", ex.getName(), ex.getMessage());
        return buildResponseEntity(
                HttpStatus.BAD_REQUEST, "error.parameter.invalid", new Object[]{ex.getName()});
    }

}
