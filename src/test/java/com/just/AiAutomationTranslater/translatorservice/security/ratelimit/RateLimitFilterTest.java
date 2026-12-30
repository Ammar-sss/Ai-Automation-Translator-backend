package com.just.AiAutomationTranslater.translatorservice.security.ratelimit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.just.AiAutomationTranslater.translatorservice.common.security.AuthUserId;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiPaths;
import com.just.AiAutomationTranslater.translatorservice.exceptions.RateLimitUnavailableException;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiErrorResponseFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.junit.jupiter.api.Assertions.assertEquals;

class RateLimitFilterTest {

    private ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        return messageSource;
    }

    private RateLimitFilter rateLimitFilter(RedisRateLimiter redisRateLimiter) {
        return new RateLimitFilter(
                new ApiErrorResponseFactory(new ObjectMapper(), messageSource()), redisRateLimiter, 20, 120, 30);
    }

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void logoutUsesPublicAuthRateLimitBucket() throws Exception {
        RedisRateLimiter redisRateLimiter = mock(RedisRateLimiter.class);
        given(redisRateLimiter.consumeToken(anyString(), eq(10), eq(Duration.ofMinutes(1))))
                .willReturn(new RedisRateLimiter.Consumption(true, 9, 0));
        RateLimitFilter filter = rateLimitFilter(redisRateLimiter);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setServletPath("/api/v1/auth/logout");
        request.setRemoteAddr("192.0.2.1");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertEquals("9", response.getHeader("X-Rate-Limit-Remaining"));
        verify(redisRateLimiter).consumeToken(
                org.mockito.ArgumentMatchers.contains("/api/v1/auth/logout"),
                eq(10),
                eq(Duration.ofMinutes(1)));
    }

    @Test
    void passwordManagementRoutesUseDedicatedRateLimits() throws Exception {
        RedisRateLimiter redisRateLimiter = mock(RedisRateLimiter.class);
        given(redisRateLimiter.consumeToken(anyString(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.any(Duration.class)))
                .willReturn(new RedisRateLimiter.Consumption(true, 9, 0));
        RateLimitFilter filter = rateLimitFilter(redisRateLimiter);

        MockHttpServletRequest requestReset = new MockHttpServletRequest();
        requestReset.setServletPath("/api/v1/auth/password/forgot");
        requestReset.setRemoteAddr("192.0.2.7");
        filter.doFilter(requestReset, new MockHttpServletResponse(), new MockFilterChain());

        MockHttpServletRequest confirmReset = new MockHttpServletRequest();
        confirmReset.setServletPath("/api/v1/auth/password/reset");
        confirmReset.setRemoteAddr("192.0.2.7");
        filter.doFilter(confirmReset, new MockHttpServletResponse(), new MockFilterChain());

        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated((AuthUserId) () -> 42L, null, List.of()));
        MockHttpServletRequest changePassword = new MockHttpServletRequest();
        changePassword.setMethod("POST");
        changePassword.setServletPath("/api/v1/users/me/password");
        changePassword.setRemoteAddr("192.0.2.7");
        filter.doFilter(changePassword, new MockHttpServletResponse(), new MockFilterChain());

        verify(redisRateLimiter).consumeToken(
                org.mockito.ArgumentMatchers.contains("hour:password-reset-request:"),
                eq(3), eq(Duration.ofHours(1)));
        verify(redisRateLimiter).consumeToken(
                org.mockito.ArgumentMatchers.contains("minute:password-reset-confirm:"),
                eq(10), eq(Duration.ofMinutes(1)));
        verify(redisRateLimiter).consumeToken(
                org.mockito.ArgumentMatchers.contains("hour:password-change:user:42"),
                eq(3), eq(Duration.ofHours(1)));
    }

    @Test
    void socialIdentityLinkUsesAuthenticatedUserRateLimitAndIsNotPublic() throws Exception {
        RedisRateLimiter redisRateLimiter = mock(RedisRateLimiter.class);
        given(redisRateLimiter.consumeToken(anyString(), eq(5), eq(Duration.ofMinutes(1))))
                .willReturn(new RedisRateLimiter.Consumption(true, 4, 0));
        RateLimitFilter filter = rateLimitFilter(redisRateLimiter);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated((AuthUserId) () -> 42L, null, List.of()));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        request.setServletPath("/api/v1/auth/social/link");
        request.setRemoteAddr("192.0.2.9");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        verify(redisRateLimiter).consumeToken(
                org.mockito.ArgumentMatchers.contains("minute:social-link:user:42"),
                eq(5), eq(Duration.ofMinutes(1)));
        org.assertj.core.api.Assertions.assertThat(ApiPaths.Auth.PUBLIC_POST_PATHS)
                .contains(ApiPaths.Auth.SOCIAL, ApiPaths.Auth.SOCIAL_NONCE)
                .doesNotContain(ApiPaths.Auth.SOCIAL_LINK);
    }

    @Test
    void redisFailureRejectsRequestInsteadOfBypassingRateLimit() throws Exception {
        RedisRateLimiter redisRateLimiter = mock(RedisRateLimiter.class);
        given(redisRateLimiter.consumeToken(anyString(), eq(10), eq(Duration.ofMinutes(1))))
                .willThrow(new RateLimitUnavailableException(new RuntimeException("redis offline")));
        RateLimitFilter filter = rateLimitFilter(redisRateLimiter);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setServletPath("/api/v1/auth/login");
        request.setRemoteAddr("192.0.2.1");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertEquals(503, response.getStatus());
        assertEquals("5", response.getHeader("Retry-After"));
    }

    @Test
    void anonymousTranslationFloodUsesOnlySmallIpBucket() throws Exception {
        RedisRateLimiter redisRateLimiter = mock(RedisRateLimiter.class);
        given(redisRateLimiter.consumeToken(anyString(), eq(5), eq(Duration.ofMinutes(1))))
                .willReturn(
                        new RedisRateLimiter.Consumption(true, 4, 0),
                        new RedisRateLimiter.Consumption(true, 3, 0),
                        new RedisRateLimiter.Consumption(true, 2, 0),
                        new RedisRateLimiter.Consumption(true, 1, 0),
                        new RedisRateLimiter.Consumption(true, 0, 0),
                        new RedisRateLimiter.Consumption(false, 0, 60_000));
        RateLimitFilter filter = rateLimitFilter(redisRateLimiter);
        MockHttpServletResponse lastResponse = null;
        for (int i = 0; i < 6; i++) {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setServletPath("/api/v1/translate");
            request.setRemoteAddr("192.0.2.2");
            request.addPreferredLocale(Locale.forLanguageTag("ar"));
            lastResponse = new MockHttpServletResponse();
            filter.doFilter(request, lastResponse, new MockFilterChain());
        }

        assertEquals(429, lastResponse.getStatus());
        assertEquals("60", lastResponse.getHeader("Retry-After"));
        org.assertj.core.api.Assertions.assertThat(lastResponse.getContentAsString())
                .contains("عدد كبير جدًا من الطلبات");
        verify(redisRateLimiter, org.mockito.Mockito.times(6)).consumeToken(
                org.mockito.ArgumentMatchers.contains("minute:translate:ip:"),
                eq(5),
                eq(Duration.ofMinutes(1)));
        verify(redisRateLimiter, never()).consumeDaily(anyString(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void registrationDailyLimitRejectsRequestWithRetryWindow() throws Exception {
        RedisRateLimiter redisRateLimiter = mock(RedisRateLimiter.class);
        given(redisRateLimiter.consumeToken(anyString(), eq(10), eq(Duration.ofMinutes(1))))
                .willReturn(new RedisRateLimiter.Consumption(true, 9, 0));
        given(redisRateLimiter.consumeDaily(org.mockito.ArgumentMatchers.contains("daily:register:"), eq(20)))
                .willReturn(new RedisRateLimiter.Consumption(false, 0, 3_600_000));
        RateLimitFilter filter = rateLimitFilter(redisRateLimiter);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setServletPath("/api/v1/auth/register");
        request.setRemoteAddr("192.0.2.3");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain filterChain = new MockFilterChain();

        filter.doFilter(request, response, filterChain);

        assertEquals(429, response.getStatus());
        assertEquals("3600", response.getHeader("Retry-After"));
        org.assertj.core.api.Assertions.assertThat(filterChain.getRequest()).isNull();
        verify(redisRateLimiter).consumeDaily(
                org.mockito.ArgumentMatchers.contains("daily:register:"), eq(20));
    }

    @Test
    void authenticatedTranslationUsesUserMinuteBucketWithoutDailyCharge() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("alice@example.com", null, List.of()));
        RedisRateLimiter redisRateLimiter = mock(RedisRateLimiter.class);
        given(redisRateLimiter.consumeToken(anyString(), eq(20), eq(Duration.ofMinutes(1))))
                .willReturn(new RedisRateLimiter.Consumption(true, 19, 0));
        RateLimitFilter filter = rateLimitFilter(redisRateLimiter);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setServletPath("/api/v1/translate");
        request.setRemoteAddr("192.0.2.4");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain filterChain = new MockFilterChain();

        filter.doFilter(request, response, filterChain);

        assertEquals(200, response.getStatus());
        verify(redisRateLimiter).consumeToken(
                org.mockito.ArgumentMatchers.contains("minute:translate:user:"),
                eq(20),
                eq(Duration.ofMinutes(1)));
        verify(redisRateLimiter, never()).consumeDaily(anyString(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void authenticatedTranslationUsesPrincipalUserIdForItsBucket() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated((AuthUserId) () -> 42L, null, List.of()));
        RedisRateLimiter redisRateLimiter = mock(RedisRateLimiter.class);
        given(redisRateLimiter.consumeToken(anyString(), eq(20), eq(Duration.ofMinutes(1))))
                .willReturn(new RedisRateLimiter.Consumption(true, 19, 0));
        RateLimitFilter filter = rateLimitFilter(redisRateLimiter);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setServletPath("/api/v1/translate");
        request.setRemoteAddr("192.0.2.4");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        verify(redisRateLimiter).consumeToken(
                org.mockito.ArgumentMatchers.contains("minute:translate:user:42"),
                eq(20),
                eq(Duration.ofMinutes(1)));
    }

    @Test
    void vocabularyReadsUsePerUserReadBucket() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("alice@example.com", null, List.of()));
        RedisRateLimiter redisRateLimiter = mock(RedisRateLimiter.class);
        given(redisRateLimiter.consumeToken(anyString(), eq(120), eq(Duration.ofMinutes(1))))
                .willReturn(new RedisRateLimiter.Consumption(true, 119, 0));
        RateLimitFilter filter = rateLimitFilter(redisRateLimiter);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("GET");
        request.setServletPath("/api/v1/vocabulary");
        request.setRemoteAddr("192.0.2.6");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        verify(redisRateLimiter).consumeToken(
                org.mockito.ArgumentMatchers.contains("minute:data:read:user:"),
                eq(120),
                eq(Duration.ofMinutes(1)));
    }

    @Test
    void vocabularyWritesUsePerUserWriteBucket() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("alice@example.com", null, List.of()));
        RedisRateLimiter redisRateLimiter = mock(RedisRateLimiter.class);
        given(redisRateLimiter.consumeToken(anyString(), eq(30), eq(Duration.ofMinutes(1))))
                .willReturn(new RedisRateLimiter.Consumption(true, 29, 0));
        RateLimitFilter filter = rateLimitFilter(redisRateLimiter);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        request.setServletPath("/api/v1/vocabulary");
        request.setRemoteAddr("192.0.2.7");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        verify(redisRateLimiter).consumeToken(
                org.mockito.ArgumentMatchers.contains("minute:data:write:user:"),
                eq(30),
                eq(Duration.ofMinutes(1)));
    }

    @Test
    void healthChecksAreLocallyLimitedWithoutRedis() throws Exception {
        RedisRateLimiter redisRateLimiter = mock(RedisRateLimiter.class);
        RateLimitFilter filter = rateLimitFilter(redisRateLimiter);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setServletPath("/actuator/health/readiness");
        request.setRemoteAddr("192.0.2.5");

        for (int i = 0; i < 60; i++) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(request, response, new MockFilterChain());
            assertEquals(200, response.getStatus());
        }

        MockHttpServletResponse rejectedResponse = new MockHttpServletResponse();
        filter.doFilter(request, rejectedResponse, new MockFilterChain());

        assertEquals(429, rejectedResponse.getStatus());
        assertEquals("60", rejectedResponse.getHeader("Retry-After"));
        verify(redisRateLimiter, never()).consumeToken(anyString(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.any(Duration.class));
        verify(redisRateLimiter, never()).consumeDaily(anyString(), org.mockito.ArgumentMatchers.anyInt());
    }
}
