package com.just.AiAutomationTranslater.translatorservice.security;

import com.just.AiAutomationTranslater.translatorservice.common.web.ApiErrorResponseFactory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;

@Component
public class CustomAccessDenialHandler implements AccessDeniedHandler {

    private final ApiErrorResponseFactory errorResponses;

    public CustomAccessDenialHandler(ApiErrorResponseFactory errorResponses) {
        this.errorResponses = errorResponses;
    }

    @Override
    public void handle(@NonNull HttpServletRequest request, HttpServletResponse response, AccessDeniedException accessDeniedException) throws IOException {
        errorResponses.write(
                response, HttpStatus.FORBIDDEN, "error.access.denied", request.getLocale());
    }
}
