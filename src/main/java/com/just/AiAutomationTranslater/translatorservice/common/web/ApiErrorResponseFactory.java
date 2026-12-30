package com.just.AiAutomationTranslater.translatorservice.common.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Locale;

@Component
@RequiredArgsConstructor
public class ApiErrorResponseFactory {

    private final ObjectMapper objectMapper;
    private final MessageSource messageSource;

    public Response<Void> fromMessage(HttpStatusCode status, String message) {
        return Response.message(status.value(), message);
    }

    public Response<Void> fromCode(HttpStatusCode status, String errorCode, String message) {
        return Response.error(status.value(), errorCode, message);
    }

    public Response<Void> fromKey(HttpStatusCode status, String messageKey, Locale locale) {
        return fromKey(status, messageKey, null, locale);
    }

    public Response<Void> fromKey(
            HttpStatusCode status, String messageKey, Object[] arguments, Locale locale) {
        String message = messageSource.getMessage(messageKey, arguments, locale);
        return fromMessage(status, message);
    }

    public void write(
            HttpServletResponse response, HttpStatusCode status, String messageKey, Locale locale)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), fromKey(status, messageKey, locale));
    }
}