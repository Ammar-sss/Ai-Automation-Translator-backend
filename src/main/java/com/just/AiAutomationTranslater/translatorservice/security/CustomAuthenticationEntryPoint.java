package com.just.AiAutomationTranslater.translatorservice.security;

import com.just.AiAutomationTranslater.translatorservice.common.web.ApiErrorResponseFactory;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

import java.io.IOException;

@Component
public class CustomAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ApiErrorResponseFactory errorResponses;

    public CustomAuthenticationEntryPoint(ApiErrorResponseFactory errorResponses) {
        this.errorResponses = errorResponses;
    }

    @Override
    public void commence(@NonNull HttpServletRequest request, HttpServletResponse response, AuthenticationException authException) throws IOException, ServletException {

        errorResponses.write(
                response, HttpStatus.UNAUTHORIZED, "error.authentication.required", request.getLocale());
    }
}
