package com.just.AiAutomationTranslater.translatorservice.exceptions;

import com.just.AiAutomationTranslater.translatorservice.res.Response;
import com.just.AiAutomationTranslater.translatorservice.security.DailyQuotaExceededException;
import com.just.AiAutomationTranslater.translatorservice.security.RateLimitUnavailableException;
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

    public GlobalExceptionsHandler(MessageSource messageSource) {
        this.messageSource = messageSource;
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }

    private ResponseEntity<Response<Void>> buildResponseEntity(HttpStatus status, String message) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Response.<Void>builder()
                        .statusCode(status.value())
                        .message(message)
                        .build());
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

        String message = message(status.is5xxServerError() ? "error.unexpected" : "error.request.processing");
        Response<Void> body = Response.<Void>builder()
                .statusCode(status.value())
                .message(message)
                .build();

        return ResponseEntity.status(status)
                .headers(errorResponse.getHeaders())   // e.g. Accept on 415
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<Response<Void>> handleNotFoundException(NotFoundException ex) {
        return buildResponseEntity(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler({
            HandlerMethodValidationException.class,
            MissingServletRequestParameterException.class,
            BadRequestException.class
    })
    public ResponseEntity<Response<Void>> handleBadRequestException(Exception ex) {
        log.warn("Bad request encountered: {}", ex.getMessage());
        return buildResponseEntity(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Response<Void>> handleInvalidArgument() {
        log.warn("Invalid request argument");
        return buildResponseEntity(HttpStatus.BAD_REQUEST, message("error.invalid.request"));
    }

    @ExceptionHandler(DailyQuotaExceededException.class)
    public ResponseEntity<Response<Void>> handleDailyQuotaExceeded(DailyQuotaExceededException ex) {
        long retryAfterSeconds = Math.max(1, (ex.getRetryAfterMillis() + 999) / 1_000);
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", Long.toString(retryAfterSeconds))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Response.message(429, message("error.daily.quota.exceeded")));
    }

    @ExceptionHandler(RateLimitUnavailableException.class)
    public ResponseEntity<Response<Void>> handleRateLimitUnavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header("Retry-After", "5")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Response.message(503, message("error.rate.limit.unavailable")));
    }

    @ExceptionHandler(UnauthorizedAccessException.class)
    public ResponseEntity<Response<Void>> handleUnauthorizedAccessException(UnauthorizedAccessException ex) {
        return buildResponseEntity(HttpStatus.UNAUTHORIZED, ex.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<Response<Void>> handleConflictException(ConflictException ex) {
        log.debug("Bad request: {}", ex.getMessage());
        return buildResponseEntity(HttpStatus.CONFLICT, ex.getMessage());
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
        return buildResponseEntity(HttpStatus.CONFLICT, "Data conflicts with an existing record");
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Response<Void>> handleConstraintViolation(ConstraintViolationException ex) {
        log.warn("Database constraint violation; constraint={}", constraintName(ex));
        return buildResponseEntity(HttpStatus.CONFLICT, "Data conflicts with an existing record");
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
                .body(Response.<Void>builder()
                        .statusCode(HttpStatus.SERVICE_UNAVAILABLE.value())
                        .message("Database temporarily unavailable. Please try again.")
                        .build());
    }

    @ExceptionHandler({TranslationAiException.class, TtsException.class})
    public ResponseEntity<Response<Void>> handleExternalAiException(RuntimeException ex) {
        return buildResponseEntity(HttpStatus.BAD_GATEWAY, ex.getMessage());
    }

    @ExceptionHandler(UnrecognizedTermException.class)
    public ResponseEntity<Response<Void>> handleUnrecognizedTerm(UnrecognizedTermException ex) {
        return buildResponseEntity(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Response<Void>> handleUnreadableBody(HttpMessageNotReadableException ex) {
        log.warn("Unreadable request body: {}", ex.getMessage());
        return buildResponseEntity(HttpStatus.BAD_REQUEST, "Malformed or invalid request body");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Response<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        log.warn("Invalid value for parameter '{}': {}", ex.getName(), ex.getMessage());
        return buildResponseEntity(HttpStatus.BAD_REQUEST, "Invalid value for parameter '" + ex.getName() + "'");
    }

}
