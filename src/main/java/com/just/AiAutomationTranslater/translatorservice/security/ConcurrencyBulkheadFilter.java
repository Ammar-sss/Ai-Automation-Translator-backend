package com.just.AiAutomationTranslater.translatorservice.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.just.AiAutomationTranslater.translatorservice.res.Response;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

@Component
public class ConcurrencyBulkheadFilter extends OncePerRequestFilter {

    private final ObjectMapper objectMapper;
    private final Semaphore translatePermits;
    private final Semaphore ttsPermits;
    private final Semaphore authHashPermits;
    private final long authHashWaitMillis;

    public ConcurrencyBulkheadFilter(
            ObjectMapper objectMapper,
            @Value("${app.bulkhead.translate-max:40}") int translateMax,
            @Value("${app.bulkhead.tts-max:20}") int ttsMax,
            @Value("${app.bulkhead.auth-hash-max:2}") int authHashMax,
            @Value("${app.bulkhead.auth-hash-wait-ms:3000}") long authHashWaitMillis) {
        if (translateMax < 1 || ttsMax < 1 || authHashMax < 1 || authHashWaitMillis < 0) {
            throw new IllegalArgumentException("Bulkhead limits must be positive and wait time non-negative");
        }
        this.objectMapper = objectMapper;
        this.translatePermits = new Semaphore(translateMax);
        this.ttsPermits = new Semaphore(ttsMax);
        this.authHashPermits = new Semaphore(authHashMax);
        this.authHashWaitMillis = authHashWaitMillis;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain) throws ServletException, IOException {
        Semaphore permits = permitsFor(request.getServletPath());
        if (permits == null) {
            filterChain.doFilter(request, response);
            return;
        }

        boolean acquired;
        try {
            acquired = permits == authHashPermits
                    ? permits.tryAcquire(authHashWaitMillis, TimeUnit.MILLISECONDS)
                    : permits.tryAcquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            acquired = false;
        }

        if (!acquired) {
            response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
            response.setHeader("Retry-After", "2");
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(
                    response.getWriter(),
                    Response.message(503, "Server is busy. Please retry shortly."));
            return;
        }

        try {
            filterChain.doFilter(request, response);
        } finally {
            permits.release();
        }
    }

    private Semaphore permitsFor(String path) {
        if (path.equals("/api/v1/translate")) {
            return translatePermits;
        }
        if (path.equals("/api/v1/tts") || path.startsWith("/api/v1/tts/")) {
            return ttsPermits;
        }
        if (path.equals("/api/v1/auth/login") || path.equals("/api/v1/auth/register")) {
            return authHashPermits;
        }
        return null;
    }
}
