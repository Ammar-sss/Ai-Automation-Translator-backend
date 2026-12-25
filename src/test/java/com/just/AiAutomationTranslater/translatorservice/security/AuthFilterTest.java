package com.just.AiAutomationTranslater.translatorservice.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiErrorResponseFactory;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiPaths;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.MalformedJwtException;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class AuthFilterTest {

    private final JwtService jwtService = mock(JwtService.class);
    private final UserDetailsService userDetailsService = mock(UserDetailsService.class);
    private final CustomAuthenticationEntryPoint entryPoint = mock(CustomAuthenticationEntryPoint.class);
    private final AuthFilter authFilter = new AuthFilter(
            jwtService, userDetailsService, entryPoint, errorResponses());

    private static ApiErrorResponseFactory errorResponses() {
        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("languages.messages");
        messages.setDefaultEncoding("UTF-8");
        return new ApiErrorResponseFactory(new ObjectMapper(), messages);
    }

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void doFilterInternal_authenticatesEnabledUserFromBearerToken() throws Exception {
        MockHttpServletRequest request = authorizedRequest("valid-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain filterChain = mock(FilterChain.class);
        Claims claims = mock(Claims.class);
        UserDetails user = mock(UserDetails.class);
        given(jwtService.parseAccessClaims("valid-token")).willReturn(claims);
        given(claims.getSubject()).willReturn("alice@example.com");
        given(userDetailsService.loadUserByUsername("alice@example.com")).willReturn(user);
        given(user.isEnabled()).willReturn(true);
        given(user.getAuthorities()).willReturn(List.of());

        authFilter.doFilter(request, response, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication().getPrincipal()).isSameAs(user);
        assertThat(SecurityContextHolder.getContext().getAuthentication().isAuthenticated()).isTrue();
        verify(filterChain).doFilter(request, response);
        verify(entryPoint, never()).commence(eq(request), eq(response), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void doFilterInternal_rejectsMalformedTokenAndDoesNotContinueChain() throws Exception {
        MockHttpServletRequest request = authorizedRequest("malformed-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain filterChain = mock(FilterChain.class);
        given(jwtService.parseAccessClaims("malformed-token"))
                .willThrow(new MalformedJwtException("Malformed token"));

        authFilter.doFilter(request, response, filterChain);

        verify(entryPoint).commence(eq(request), eq(response), org.mockito.ArgumentMatchers.any(AuthenticationException.class));
        verifyNoInteractions(userDetailsService, filterChain);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void doFilterInternal_rejectsDisabledUser() throws Exception {
        MockHttpServletRequest request = authorizedRequest("valid-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain filterChain = mock(FilterChain.class);
        Claims claims = mock(Claims.class);
        UserDetails user = mock(UserDetails.class);
        given(jwtService.parseAccessClaims("valid-token")).willReturn(claims);
        given(claims.getSubject()).willReturn("alice@example.com");
        given(userDetailsService.loadUserByUsername("alice@example.com")).willReturn(user);
        given(user.isEnabled()).willReturn(false);

        authFilter.doFilter(request, response, filterChain);

        verify(entryPoint).commence(eq(request), eq(response), org.mockito.ArgumentMatchers.any(BadCredentialsException.class));
        verifyNoInteractions(filterChain);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void doFilterInternal_returnsServiceUnavailableWhenUserStoreIsUnavailable() throws Exception {
        MockHttpServletRequest request = authorizedRequest("valid-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain filterChain = mock(FilterChain.class);
        Claims claims = mock(Claims.class);
        given(jwtService.parseAccessClaims("valid-token")).willReturn(claims);
        given(claims.getSubject()).willReturn("alice@example.com");
        given(userDetailsService.loadUserByUsername("alice@example.com"))
                .willThrow(new DataAccessResourceFailureException("database offline"));

        authFilter.doFilter(request, response, filterChain);

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getHeader("Retry-After")).isEqualTo("5");
        assertThat(response.getContentType()).isEqualTo("application/json");
        assertThat(new ObjectMapper().readTree(response.getContentAsString()).get("statusCode").asInt())
                .isEqualTo(503);
        verifyNoInteractions(entryPoint, filterChain);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void doFilterInternal_skipsAuthenticationForPublicPostPaths() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        request.setServletPath(ApiPaths.Auth.LOGIN);
        request.addHeader("Authorization", "Bearer malformed-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain filterChain = mock(FilterChain.class);

        authFilter.doFilter(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        verifyNoInteractions(jwtService, userDetailsService, entryPoint);
    }

    private MockHttpServletRequest authorizedRequest(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + token);
        return request;
    }
}