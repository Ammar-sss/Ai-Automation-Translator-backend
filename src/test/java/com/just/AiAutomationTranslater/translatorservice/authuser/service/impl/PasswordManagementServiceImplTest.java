package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.PasswordResetToken;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.event.PasswordResetEmailEvent;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.PasswordResetTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.RefreshTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import com.just.AiAutomationTranslater.translatorservice.security.CurrentUser;
import com.just.AiAutomationTranslater.translatorservice.authuser.security.VerificationCodeHasher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class PasswordManagementServiceImplTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordResetTokenRepository passwordResetTokenRepository;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private VerificationCodeHasher verificationCodeHasher;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private MessageSource messageSource;

    @Mock
    private CurrentUser currentUser;

    @InjectMocks
    private PasswordManagementServiceImpl passwordManagementService;

    @BeforeEach
    void setUp() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        ReflectionTestUtils.setField(passwordManagementService, "codeExpirationMinutes", 10L);
        ReflectionTestUtils.setField(passwordManagementService, "maxResetAttempts", 5);
        ReflectionTestUtils.setField(passwordManagementService, "maxCodesPerDay", 10);
        lenient().when(messageSource.getMessage(anyString(), isNull(), any(Locale.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @AfterEach
    void resetLocale() {
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    void requestPasswordReset_normalizesEmailAndStoresOnlyCodeHash() {
        User user = user();
        given(userRepository.findByEmailForUpdate("user@example.com")).willReturn(Optional.of(user));
        given(passwordResetTokenRepository.findTopByUserIdOrderByCreatedAtDesc(7L)).willReturn(Optional.empty());
        given(verificationCodeHasher.hash(eq(7L), anyString())).willReturn("test-hash");

        passwordManagementService.requestPasswordReset(" USER@EXAMPLE.COM ");

        ArgumentCaptor<PasswordResetToken> tokenCaptor = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(passwordResetTokenRepository).save(tokenCaptor.capture());
        ArgumentCaptor<PasswordResetEmailEvent> eventCaptor = ArgumentCaptor.forClass(PasswordResetEmailEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        String code = eventCaptor.getValue().code();
        assertThat(code).matches("\\d{6}");
        assertThat(tokenCaptor.getValue().getTokenHash()).isEqualTo("test-hash");
        assertThat(tokenCaptor.getValue().getTokenHash()).doesNotContain(code);
        assertThat(eventCaptor.getValue().email()).isEqualTo("user@example.com");
        verify(verificationCodeHasher).hash(7L, code);
    }

    @Test
    void requestPasswordReset_forUnknownEmailDoesNotPublishEmail() {
        given(userRepository.findByEmailForUpdate("unknown@example.com")).willReturn(Optional.empty());

        passwordManagementService.requestPasswordReset("unknown@example.com");

        verifyNoInteractions(passwordResetTokenRepository, eventPublisher, verificationCodeHasher);
    }

    @Test
    void requestPasswordReset_doesNotIssueMoreCodesAfterDailyLimit() {
        User user = user();
        given(userRepository.findByEmailForUpdate("user@example.com")).willReturn(Optional.of(user));
        given(passwordResetTokenRepository.countByUserIdAndCreatedAtAfter(eq(7L), any(Instant.class)))
                .willReturn(10L);

        passwordManagementService.requestPasswordReset("user@example.com");

        verify(passwordResetTokenRepository, never()).save(any(PasswordResetToken.class));
        verifyNoInteractions(eventPublisher, verificationCodeHasher);
    }

    @Test
    void resetPassword_withValidCodeUpdatesPasswordAndRevokesSessions() {
        User user = user();
        PasswordResetToken token = token(user, Instant.now().plusSeconds(600));
        given(userRepository.findByEmailForUpdate("user@example.com")).willReturn(Optional.of(user));
        given(passwordResetTokenRepository.findTopByUserIdOrderByCreatedAtDesc(7L))
                .willReturn(Optional.of(token));
        given(passwordResetTokenRepository.incrementAttempts(eq(12L), eq(5), any(Instant.class))).willReturn(1);
        given(verificationCodeHasher.hash(7L, "123456")).willReturn("expected-hash");
        given(passwordResetTokenRepository.markUsed(eq(12L), any(Instant.class))).willReturn(1);
        given(passwordEncoder.matches("NewPass1!", "encoded-old-password")).willReturn(false);
        given(passwordEncoder.encode("NewPass1!")).willReturn("encoded-new-password");

        passwordManagementService.resetPassword("user@example.com", "123456", "NewPass1!");

        assertThat(user.getPassword()).isEqualTo("encoded-new-password");
        verify(userRepository).saveAndFlush(user);
        verify(refreshTokenRepository).revokeAllByUserEmail(eq(user.getEmail()), any(Instant.class));
        verify(passwordResetTokenRepository).markUsed(eq(12L), any(Instant.class));
    }

    @Test
    void resetPassword_withWrongCodeRecordsAttemptAndDoesNotChangePassword() {
        User user = user();
        PasswordResetToken token = token(user, Instant.now().plusSeconds(600));
        given(userRepository.findByEmailForUpdate("user@example.com")).willReturn(Optional.of(user));
        given(passwordResetTokenRepository.findTopByUserIdOrderByCreatedAtDesc(7L))
                .willReturn(Optional.of(token));
        given(passwordResetTokenRepository.incrementAttempts(eq(12L), eq(5), any(Instant.class))).willReturn(1);
        given(verificationCodeHasher.hash(7L, "999999")).willReturn("wrong-hash");

        assertThatThrownBy(() -> passwordManagementService.resetPassword(
                "user@example.com", "999999", "NewPass1!"))
                .isInstanceOf(UnauthorizedAccessException.class);

        verify(passwordResetTokenRepository).incrementAttempts(eq(12L), eq(5), any(Instant.class));
        verify(passwordResetTokenRepository, never()).markUsed(any(), any());
        verify(userRepository, never()).save(any(User.class));
        verifyNoInteractions(refreshTokenRepository);
    }

    @Test
    void resetPassword_withExpiredCodeRejectsWithoutChangingPassword() {
        User user = user();
        PasswordResetToken token = token(user, Instant.now().minusSeconds(1));
        given(userRepository.findByEmailForUpdate("user@example.com")).willReturn(Optional.of(user));
        given(passwordResetTokenRepository.findTopByUserIdOrderByCreatedAtDesc(7L))
                .willReturn(Optional.of(token));

        assertThatThrownBy(() -> passwordManagementService.resetPassword(
                "user@example.com", "123456", "NewPass1!"))
                .isInstanceOf(UnauthorizedAccessException.class);

        verify(passwordResetTokenRepository, never()).incrementAttempts(any(), anyInt(), any());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void changePassword_checksCurrentPasswordThenRevokesSessions() {
        User user = user();
        given(currentUser.getId()).willReturn(7L);
        given(userRepository.findByIdForUpdate(7L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("OldPass1!", "encoded-old-password")).willReturn(true);
        given(passwordEncoder.matches("NewPass1!", "encoded-old-password")).willReturn(false);
        given(passwordEncoder.encode("NewPass1!")).willReturn("encoded-new-password");

        passwordManagementService.changePassword("OldPass1!", "NewPass1!");

        assertThat(user.getPassword()).isEqualTo("encoded-new-password");
        verify(userRepository).saveAndFlush(user);
        verify(refreshTokenRepository).revokeAllByUserEmail(eq(user.getEmail()), any(Instant.class));
    }

    @Test
    void changePassword_withIncorrectCurrentPasswordDoesNotChangePassword() {
        User user = user();
        given(currentUser.getId()).willReturn(7L);
        given(userRepository.findByIdForUpdate(7L)).willReturn(Optional.of(user));
        given(passwordEncoder.matches("WrongPass1!", "encoded-old-password")).willReturn(false);

        assertThatThrownBy(() -> passwordManagementService.changePassword("WrongPass1!", "NewPass1!"))
                .isInstanceOf(UnauthorizedAccessException.class);

        verify(userRepository, never()).save(any(User.class));
        verifyNoInteractions(refreshTokenRepository);
    }

    private User user() {
        return User.builder()
                .id(7L)
                .username("user")
                .email("user@example.com")
                .password("encoded-old-password")
                .enabled(true)
                .emailVerified(true)
                .build();
    }

    private PasswordResetToken token(User user, Instant expiresAt) {
        return PasswordResetToken.builder()
                .id(12L)
                .user(user)
                .tokenHash("expected-hash")
                .expiresAt(expiresAt)
                .build();
    }
}