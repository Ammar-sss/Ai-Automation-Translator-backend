package com.just.AiAutomationTranslater.translatorservice.security.ratelimit;

import com.just.AiAutomationTranslater.translatorservice.common.web.ApiErrorResponseFactory;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiPaths;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

@Component
public class ConcurrencyBulkheadFilter extends OncePerRequestFilter {

    private final ApiErrorResponseFactory errorResponses;
    private final Semaphore translatePermits;
    private final Semaphore ttsPermits;
    private final Semaphore authHashPermits;
    private final long authHashWaitMillis;

    public ConcurrencyBulkheadFilter(
            ApiErrorResponseFactory errorResponses,
            @Value("${app.bulkhead.translate-max:40}") int translateMax,
            @Value("${app.bulkhead.tts-max:20}") int ttsMax,
            @Value("${app.bulkhead.auth-hash-max:#{T(java.lang.Runtime).getRuntime().availableProcessors()}}") int authHashMax,
            @Value("${app.bulkhead.auth-hash-wait-ms:3000}") long authHashWaitMillis) {
        if (translateMax < 1 || ttsMax < 1 || authHashMax < 1 || authHashWaitMillis < 0) {
            throw new IllegalArgumentException("Bulkhead limits must be positive and wait time non-negative");
        }
        this.errorResponses = errorResponses;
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
            response.setHeader("Retry-After", "2");
            errorResponses.write(
                    response, HttpStatus.SERVICE_UNAVAILABLE, "error.server.busy", request.getLocale());
            return;
        }

        try {
            filterChain.doFilter(request, response);
        } finally {
            permits.release();
        }
    }

    private Semaphore permitsFor(String path) {
        if (path.equals(ApiPaths.TRANSLATE)) {
            return translatePermits;
        }
        if (path.equals(ApiPaths.TTS) || path.startsWith(ApiPaths.TTS + "/")) {
            return ttsPermits;
        }
        if (path.equals(ApiPaths.Auth.LOGIN)
                || path.equals(ApiPaths.Auth.REGISTER)
                || path.equals(ApiPaths.Auth.PASSWORD_FORGOT)
                || path.equals(ApiPaths.Auth.PASSWORD_RESET)
                || path.equals(ApiPaths.Users.ME_PASSWORD)) {
            return authHashPermits;
        }
        return null;
    }
}
