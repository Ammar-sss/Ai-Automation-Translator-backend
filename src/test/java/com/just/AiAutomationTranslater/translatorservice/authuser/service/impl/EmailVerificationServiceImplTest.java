package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.ResendVerificationRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.VerifyEmailRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.PendingRegistration;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.VerificationToken;
import com.just.AiAutomationTranslater.translatorservice.authuser.event.VerificationEmailEvent;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.PendingRegistrationRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.repository.RoleRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.VerificationTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import com.just.AiAutomationTranslater.translatorservice.authuser.security.VerificationCodeHasher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.matches;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class EmailVerificationServiceImplTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PendingRegistrationRepository pendingRegistrationRepository;

    @Mock
    private VerificationTokenRepository verificationTokenRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private VerificationCodeHasher verificationCodeHasher;


    @Spy
    private ResourceBundleMessageSource messageSource = messageSource();

    @InjectMocks
    private EmailVerificationServiceImpl emailVerificationService;

    private static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        return messageSource;
    }

    @BeforeEach
    void setUp() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        ReflectionTestUtils.setField(emailVerificationService, "codeExpirationMinutes", 3L);
        ReflectionTestUtils.setField(emailVerificationService, "maxVerificationAttempts", 5);
        ReflectionTestUtils.setField(emailVerificationService, "maxCodesPerDay", 10);
        org.mockito.Mockito.lenient().when(pendingRegistrationRepository.findByEmailForUpdate(any()))
                .thenReturn(Optional.empty());
    }

    @AfterEach
    void resetLocale() {
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    void verifyEmail_whenCodeMatches_marksTokenUsedVerifiesUserAndPreservesRegisteredPassword() {
        User user = user();
        VerificationToken token = VerificationToken.builder()
                .id(12L)
                .user(user)
                .tokenHash("expected-hash")
                .expiresAt(Instant.now().plusSeconds(120))
                .build();
        given(userRepository.findByEmail("user@example.com")).willReturn(Optional.of(user));
        given(verificationTokenRepository.findTopByUserIdOrderByCreatedAtDesc(7L))
                .willReturn(Optional.of(token));
        given(verificationTokenRepository.incrementAttempts(12L, 5)).willReturn(1);
        given(verificationCodeHasher.hash(7L, "123456")).willReturn("expected-hash");
        given(verificationTokenRepository.markUsed(eq(12L), any(Instant.class))).willReturn(1);

        emailVerificationService.verifyEmail(verificationRequest(" USER@EXAMPLE.COM ", "123456"));

        assertThat(user.isEmailVerified()).isTrue();
        assertThat(user.getPassword()).isEqualTo("registered-encoded-password");
        verify(verificationTokenRepository).incrementAttempts(12L, 5);
        InOrder order = inOrder(verificationTokenRepository, userRepository);
        order.verify(verificationTokenRepository).markUsed(eq(12L), any(Instant.class));
        order.verify(userRepository).save(user);
    }

    @Test
    void verifyEmail_whenCodeDoesNotMatch_rejectsAndDoesNotConsumeToken() {
        User user = user();
        VerificationToken token = VerificationToken.builder()
                .id(12L)
                .user(user)
                .tokenHash("expected-hash")
                .expiresAt(Instant.now().plusSeconds(120))
                .build();
        given(userRepository.findByEmail("user@example.com")).willReturn(Optional.of(user));
        given(verificationTokenRepository.findTopByUserIdOrderByCreatedAtDesc(7L))
                .willReturn(Optional.of(token));
        given(verificationTokenRepository.incrementAttempts(12L, 5)).willReturn(1);
        given(verificationCodeHasher.hash(7L, "654321")).willReturn("different-hash");

        assertThatThrownBy(() -> emailVerificationService.verifyEmail(
                verificationRequest("user@example.com", "654321")))
                .isInstanceOf(UnauthorizedAccessException.class);

        assertThat(user.getPassword()).isEqualTo("registered-encoded-password");
        verify(verificationTokenRepository, never()).markUsed(eq(12L), any(Instant.class));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void verifyEmail_whenPendingRegistrationCodeMatches_createsUserWithOriginalEncodedPassword() {
        PendingRegistration pending = PendingRegistration.builder()
                .id(19L)
                .email("user@example.com")
                .username("pending-user")
                .passwordHash("registered-encoded-password")
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
        VerificationToken token = VerificationToken.builder()
                .id(22L)
                .pendingRegistration(pending)
                .tokenHash("expected-hash")
                .expiresAt(Instant.now().plusSeconds(120))
                .build();
        Role role = Role.builder().id(1L).roleName("USER").build();
        given(pendingRegistrationRepository.findByEmailForUpdate("user@example.com"))
                .willReturn(Optional.of(pending));
        given(verificationTokenRepository.findTopByPendingRegistrationIdOrderByCreatedAtDesc(19L))
                .willReturn(Optional.of(token));
        given(verificationTokenRepository.incrementAttempts(22L, 5)).willReturn(1);
        given(verificationCodeHasher.hashPendingRegistration(19L, "123456")).willReturn("expected-hash");
        given(verificationTokenRepository.markUsed(eq(22L), any(Instant.class))).willReturn(1);
        given(roleRepository.findByRoleName("USER")).willReturn(Optional.of(role));
        given(userRepository.saveAndFlush(any(User.class))).willAnswer(invocation -> invocation.getArgument(0));

        emailVerificationService.verifyEmail(verificationRequest("user@example.com", "123456"));

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(userCaptor.capture());
        User createdUser = userCaptor.getValue();
        assertThat(createdUser.getEmail()).isEqualTo("user@example.com");
        assertThat(createdUser.getUsername()).isEqualTo("pending-user");
        assertThat(createdUser.getPassword()).isEqualTo("registered-encoded-password");
        assertThat(createdUser.isEmailVerified()).isTrue();
        assertThat(createdUser.getRoles()).containsExactly(role);
        verify(verificationTokenRepository).deleteByPendingRegistrationId(19L);
        verify(pendingRegistrationRepository).delete(pending);
    }

    @Test
    void verifyEmail_whenPendingRegistrationCodeDoesNotMatch_doesNotCreateUser() {
        PendingRegistration pending = PendingRegistration.builder()
                .id(19L)
                .email("user@example.com")
                .username("pending-user")
                .passwordHash("registered-encoded-password")
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
        VerificationToken token = VerificationToken.builder()
                .id(22L)
                .pendingRegistration(pending)
                .tokenHash("expected-hash")
                .expiresAt(Instant.now().plusSeconds(120))
                .build();
        given(pendingRegistrationRepository.findByEmailForUpdate("user@example.com"))
                .willReturn(Optional.of(pending));
        given(verificationTokenRepository.findTopByPendingRegistrationIdOrderByCreatedAtDesc(19L))
                .willReturn(Optional.of(token));
        given(verificationTokenRepository.incrementAttempts(22L, 5)).willReturn(1);
        given(verificationCodeHasher.hashPendingRegistration(19L, "000000")).willReturn("wrong-hash");

        assertThatThrownBy(() -> emailVerificationService.verifyEmail(
                verificationRequest("user@example.com", "000000")))
                .isInstanceOf(UnauthorizedAccessException.class);

        verify(userRepository, never()).saveAndFlush(any(User.class));
        verify(verificationTokenRepository, never()).markUsed(eq(22L), any(Instant.class));
        verify(pendingRegistrationRepository, never()).delete(pending);
    }

    @Test
    void verifyEmail_invalidCodeUsesRequestLocale() {
        LocaleContextHolder.setLocale(Locale.forLanguageTag("ar"));
        given(userRepository.findByEmail("user@example.com")).willReturn(Optional.empty());

        assertThatThrownBy(() -> emailVerificationService.verifyEmail(
                verificationRequest("user@example.com", "123456")))
                .isInstanceOf(UnauthorizedAccessException.class)
                .hasMessage("رمز التحقق غير صالح أو منتهي الصلاحية");
    }

    @Test
    void verifyEmail_whenUserIsAlreadyVerified_returnsGenericVerificationFailure() {
        User user = user();
        user.setEmailVerified(true);
        given(userRepository.findByEmail("user@example.com")).willReturn(Optional.of(user));

        assertThatThrownBy(() -> emailVerificationService.verifyEmail(
                verificationRequest("user@example.com", "123456")))
                .isInstanceOf(UnauthorizedAccessException.class)
                .hasMessage("Invalid or expired verification code");

        verify(verificationTokenRepository, never()).findTopByUserIdOrderByCreatedAtDesc(7L);
    }

    @Test
    void verifyEmail_whenUserDoesNotExistReturnsGenericVerificationFailure() {
        given(userRepository.findByEmail("missing@example.com")).willReturn(Optional.empty());

        assertThatThrownBy(() -> emailVerificationService.verifyEmail(
                verificationRequest("missing@example.com", "123456")))
                .isInstanceOf(UnauthorizedAccessException.class)
                .hasMessage("Invalid or expired verification code");
    }

    @Test
    void resendVerification_whenRecentCodeExists_doesNotIssueAnotherCode() {
        User user = user();
        VerificationToken recentToken = VerificationToken.builder()
                .user(user)
                .createdAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(120))
                .tokenHash("existing-hash")
                .build();
        given(userRepository.findByEmail("user@example.com")).willReturn(Optional.of(user));
        given(verificationTokenRepository.findTopByUserIdOrderByCreatedAtDesc(7L))
                .willReturn(Optional.of(recentToken));

        emailVerificationService.resendVerification(resendRequest(" USER@EXAMPLE.COM "));

        verify(verificationTokenRepository, never())
                .countByUserIdAndCreatedAtAfter(eq(7L), any(Instant.class));
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void issueVerificationCode_whenDailyLimitIsReached_doesNotCreateTokenOrPublishEvent() {
        User user = user();
        given(verificationTokenRepository.countByUserIdAndCreatedAtAfter(eq(7L), any(Instant.class)))
                .willReturn(10L);

        emailVerificationService.issueVerificationCode(user);

        verify(verificationTokenRepository, never()).supersedeActive(eq(7L), any(Instant.class));
        verify(verificationTokenRepository, never()).save(any(VerificationToken.class));
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void issueVerificationCode_whenUnderDailyLimitStoresHashAndPublishesEmailEvent() {
        User user = user();
        LocaleContextHolder.setLocale(Locale.forLanguageTag("ar"));
        given(verificationTokenRepository.countByUserIdAndCreatedAtAfter(eq(7L), any(Instant.class)))
                .willReturn(2L);
        given(verificationCodeHasher.hash(eq(7L), matches("\\d{6}"))).willReturn("new-token-hash");
        ArgumentCaptor<VerificationToken> tokenCaptor = ArgumentCaptor.forClass(VerificationToken.class);
        ArgumentCaptor<Object> eventCaptor = ArgumentCaptor.forClass(Object.class);

        emailVerificationService.issueVerificationCode(user);

        verify(verificationTokenRepository).supersedeActive(eq(7L), any(Instant.class));
        verify(verificationTokenRepository).save(tokenCaptor.capture());
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertThat(tokenCaptor.getValue().getTokenHash()).isEqualTo("new-token-hash");
        assertThat(tokenCaptor.getValue().getUser()).isSameAs(user);
        assertThat(tokenCaptor.getValue().getExpiresAt()).isAfter(Instant.now());
        assertThat(eventCaptor.getValue()).isInstanceOf(VerificationEmailEvent.class);
        VerificationEmailEvent event = (VerificationEmailEvent) eventCaptor.getValue();
        assertThat(event.email()).isEqualTo("user@example.com");
        assertThat(event.username()).isEqualTo("test-user");
        assertThat(event.code()).matches("\\d{6}");
        assertThat(event.locale()).isEqualTo(Locale.forLanguageTag("ar"));
    }

    private User user() {
        return User.builder()
                .id(7L)
                .email("user@example.com")
                .username("test-user")
                .password("registered-encoded-password")
                .build();
    }

    private VerifyEmailRequest verificationRequest(String email, String code) {
        VerifyEmailRequest request = new VerifyEmailRequest();
        request.setEmail(email);
        request.setCode(code);
        return request;
    }

    private ResendVerificationRequest resendRequest(String email) {
        ResendVerificationRequest request = new ResendVerificationRequest();
        request.setEmail(email);
        return request;
    }
}