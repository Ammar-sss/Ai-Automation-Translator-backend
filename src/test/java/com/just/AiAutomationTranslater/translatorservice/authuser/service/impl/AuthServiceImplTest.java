package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.*;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.RefreshToken;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.PendingRegistration;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.VerificationToken;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.UserIdentity;
import com.just.AiAutomationTranslater.translatorservice.authuser.event.VerificationEmailEvent;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.RefreshTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.PendingRegistrationRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserIdentityRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.VerificationTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.EmailVerificationService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.OAuthTokenVerifier;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.RefreshTokenService;
import com.just.AiAutomationTranslater.translatorservice.exceptions.BadRequestException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.AccountLinkRequiredException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.ConflictException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.repository.RoleRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.security.VerificationCodeHasher;
import com.just.AiAutomationTranslater.translatorservice.common.crypto.TokenHasher;
import com.just.AiAutomationTranslater.translatorservice.security.JwtService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.modelmapper.ModelMapper;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("AuthServiceImpl Unit Tests")
class AuthServiceImplTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PendingRegistrationRepository pendingRegistrationRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private VerificationTokenRepository verificationTokenRepository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private JwtService jwtService;

    @Mock
    private VerificationCodeHasher verificationCodeHasher;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private EmailVerificationService emailVerificationService;

    @Mock
    private RefreshTokenService refreshTokenService;

    @Mock
    private UserIdentityRepository userIdentityRepository;

    @Mock
    private OAuthTokenVerifier oauthTokenVerifier;

    @Mock
    private OAuthNonceService oauthNonceService;

    @Mock
    private ModelMapper modelMapper;

    @Mock
    private TransactionTemplate transactionTemplate;

    @Spy
    private ResourceBundleMessageSource messageSource = messageSource();

    @InjectMocks
    private AuthServiceImpl authService;

    @InjectMocks
    private RefreshTokenServiceImpl refreshTokenServiceImpl;

    @InjectMocks
    private EmailVerificationServiceImpl emailVerificationServiceImpl;

    @Captor
    private ArgumentCaptor<User> userCaptor;

    @Captor
    private ArgumentCaptor<RefreshToken> refreshTokenCaptor;

    @Captor
    private ArgumentCaptor<UserIdentity> userIdentityCaptor;

    @Captor
    private ArgumentCaptor<PendingRegistration> pendingRegistrationCaptor;

    private User testUser;
    private Role userRole;
    private LoginRequest validLoginRequest;
    private RegisterRequest validRegisterRequest;
    private String testEmail;
    private String testPassword;
    private String testRefreshToken;
    private String hashedRefreshToken;

    private static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        return messageSource;
    }

    @BeforeEach
    void setUp() {
        testEmail = "test@example.com";
        testPassword = "Password123!";
        testRefreshToken = "refresh-token-jwt";
        hashedRefreshToken = TokenHasher.sha256(testRefreshToken);
        ReflectionTestUtils.setField(authService, "dummyPasswordHash", "dummy-password-hash");
        lenient().when(verificationCodeHasher.hash(anyLong(), anyString()))
                .thenAnswer(invocation -> TokenHasher.sha256(
                        invocation.getArgument(0) + ":" + invocation.getArgument(1)));
        lenient().when(verificationCodeHasher.hashPendingRegistration(anyLong(), anyString()))
                .thenAnswer(invocation -> TokenHasher.sha256(
                        "pending-registration:" + invocation.getArgument(0) + ":" + invocation.getArgument(1)));

        ReflectionTestUtils.setField(emailVerificationServiceImpl, "codeExpirationMinutes", 3L);
        ReflectionTestUtils.setField(emailVerificationServiceImpl, "maxVerificationAttempts", 5);
        ReflectionTestUtils.setField(emailVerificationServiceImpl, "maxCodesPerDay", 10);
        ReflectionTestUtils.setField(authService, "pendingRegistrationExpirationHours", 24L);

        lenient().when(pendingRegistrationRepository.findByEmailForUpdate(anyString()))
                .thenReturn(Optional.empty());
        lenient().when(pendingRegistrationRepository.save(any(PendingRegistration.class)))
                .thenAnswer(invocation -> {
                    PendingRegistration registration = invocation.getArgument(0);
                    registration.setId(88L);
                    return registration;
                });

        lenient().doAnswer(invocation -> {
            emailVerificationServiceImpl.issueVerificationCode(invocation.getArgument(0, User.class));
            return null;
        }).when(emailVerificationService).issueVerificationCode(any(User.class));

        lenient().doAnswer(invocation -> {
            emailVerificationServiceImpl.issueVerificationCode(invocation.getArgument(0, PendingRegistration.class));
            return null;
        }).when(emailVerificationService).issueVerificationCode(any(PendingRegistration.class));

        userRole = Role.builder()
                .id(1L)
                .roleName("USER")
                .build();

        testUser = User.builder()
                .id(1L)
                .username("testuser")
                .email(testEmail)
                .password("encoded-password")
                .enabled(true)
                .emailVerified(true)
                .failedAttempts(0)
                .lockUntil(null)
                .lastLoginAttempt(null)
                .roles(new HashSet<>(Set.of(userRole)))
                .build();

        validLoginRequest = new LoginRequest();
        validLoginRequest.setEmail(testEmail);
        validLoginRequest.setPassword(testPassword);

        validRegisterRequest = new RegisterRequest();
        validRegisterRequest.setUsername("testuser");
        validRegisterRequest.setEmail(testEmail);
        validRegisterRequest.setPassword(testPassword);
        lenient().when(transactionTemplate.execute(any()))
                .thenAnswer(inv -> ((TransactionCallback<?>) inv.getArgument(0)).doInTransaction(null));
    }

    @Test
    void toStringNeverContainsCode() {
        var event = new VerificationEmailEvent("ali@example.com", "Ali", "482913");
        assertThat(event.toString()).doesNotContain("482913").doesNotContain("ali@example.com");
    }

    @Nested
    @DisplayName("socialLogin() Tests")
    class SocialLoginTests {

        @Test
        void socialLogin_newVerifiedIdentityCreatesPasswordlessUserAndSession() {
            VerifiedOAuthIdentity verified = new VerifiedOAuthIdentity(
                    "google", "https://accounts.google.com", "google-subject", "new@example.com", "New User");
            SocialLoginRequest request = new SocialLoginRequest();
            request.setProvider("google");
            request.setIdToken("provider-id-token");
            request.setNonce("server-nonce");
            LoginResponse expected = new LoginResponse();
            given(oauthTokenVerifier.verify("google", "provider-id-token", "server-nonce")).willReturn(verified);
            given(userIdentityRepository.findByIssuerAndSubject(verified.issuer(), verified.subject()))
                    .willReturn(Optional.empty());
            given(userRepository.findByEmail(verified.email())).willReturn(Optional.empty());
            given(roleRepository.findByRoleName("USER")).willReturn(Optional.of(userRole));
            given(userRepository.save(any(User.class))).willAnswer(invocation -> invocation.getArgument(0));
            given(userIdentityRepository.save(any(UserIdentity.class)))
                    .willAnswer(invocation -> invocation.getArgument(0));
            given(refreshTokenService.createSession(any(User.class))).willReturn(expected);

            LoginResponse response = authService.socialLogin(request);

            assertThat(response).isSameAs(expected);
            ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
            verify(userRepository).save(userCaptor.capture());
            User newUser = userCaptor.getValue();
            assertThat(newUser.getUsername()).isEqualTo("New User");
            assertThat(newUser.getEmail()).isEqualTo("new@example.com");
            assertThat(newUser.getPassword()).isNull();
            assertThat(newUser.isEmailVerified()).isTrue();
            verify(userIdentityRepository).save(userIdentityCaptor.capture());
            assertThat(userIdentityCaptor.getValue().getUser()).isSameAs(newUser);
            assertThat(userIdentityCaptor.getValue().getIssuer()).isEqualTo(verified.issuer());
            assertThat(userIdentityCaptor.getValue().getSubject()).isEqualTo(verified.subject());
            verify(oauthNonceService).consume("google", "server-nonce");
            verify(refreshTokenService).createSession(newUser);
        }

        @Test
        void socialLogin_knownIdentityUsesExistingUserWithoutChangingAccountData() {
            VerifiedOAuthIdentity verified = new VerifiedOAuthIdentity(
                    "google", "https://accounts.google.com", "google-subject", "google@example.com", null);
            SocialLoginRequest request = new SocialLoginRequest();
            request.setProvider("google");
            request.setIdToken("provider-id-token");
            request.setNonce("server-nonce");
            User existingUser = User.builder()
                    .id(22L)
                    .username("Original Name")
                    .email("original@example.com")
                    .password("existing-password-hash")
                    .enabled(true)
                    .emailVerified(true)
                    .roles(new HashSet<>(Set.of(userRole)))
                    .build();
            UserIdentity existingIdentity = UserIdentity.builder()
                    .user(existingUser)
                    .issuer(verified.issuer())
                    .subject(verified.subject())
                    .build();
            LoginResponse expected = new LoginResponse();
            given(oauthTokenVerifier.verify("google", "provider-id-token", "server-nonce")).willReturn(verified);
            given(userIdentityRepository.findByIssuerAndSubject(verified.issuer(), verified.subject()))
                    .willReturn(Optional.of(existingIdentity));
            given(refreshTokenService.createSession(existingUser)).willReturn(expected);

            LoginResponse response = authService.socialLogin(request);

            assertThat(response).isSameAs(expected);
            assertThat(existingUser.getUsername()).isEqualTo("Original Name");
            assertThat(existingUser.getEmail()).isEqualTo("original@example.com");
            verify(userRepository, never()).save(any(User.class));
            verify(userIdentityRepository, never()).save(any(UserIdentity.class));
            verify(refreshTokenService).createSession(existingUser);
        }

        @Test
        void socialLogin_matchingUnlinkedEmailReturnsConflictWithoutCreatingUser() {
            VerifiedOAuthIdentity verified = new VerifiedOAuthIdentity(
                    "google", "https://accounts.google.com", "unlinked-subject", testEmail, "New Name");
            SocialLoginRequest request = new SocialLoginRequest();
            request.setProvider("google");
            request.setIdToken("provider-id-token");
            request.setNonce("server-nonce");
            given(oauthTokenVerifier.verify("google", "provider-id-token", "server-nonce")).willReturn(verified);
            given(userIdentityRepository.findByIssuerAndSubject(verified.issuer(), verified.subject()))
                    .willReturn(Optional.empty());
            given(userRepository.findByEmail(testEmail)).willReturn(Optional.of(testUser));

            assertThatThrownBy(() -> authService.socialLogin(request))
                    .isInstanceOf(AccountLinkRequiredException.class)
                    .hasMessage("This email belongs to an existing account. Sign in to that account, then link this provider.");

            verify(userRepository, never()).save(any(User.class));
            verify(userIdentityRepository, never()).save(any(UserIdentity.class));
            verify(refreshTokenService, never()).createSession(any(User.class));
        }
    }

    @Nested
    @DisplayName("linkSocialIdentity() Tests")
    class SocialIdentityLinkTests {

        @Test
        void linkSocialIdentity_verifiedOwnerMatchesEmailLinksIdentityAndReturnsSession() {
            VerifiedOAuthIdentity verified = new VerifiedOAuthIdentity(
                    "google", "https://accounts.google.com", "google-link-subject", testEmail, "Original Name");
            SocialLoginRequest request = new SocialLoginRequest();
            request.setProvider("google");
            request.setIdToken("provider-id-token");
            request.setNonce("server-nonce");
            LoginResponse expected = new LoginResponse();
            given(oauthTokenVerifier.verify("google", "provider-id-token", "server-nonce")).willReturn(verified);
            given(userRepository.findByIdForUpdate(1L)).willReturn(Optional.of(testUser));
            given(userIdentityRepository.findByIssuerAndSubject(verified.issuer(), verified.subject()))
                    .willReturn(Optional.empty());
            given(userIdentityRepository.save(any(UserIdentity.class)))
                    .willAnswer(invocation -> invocation.getArgument(0));
            given(refreshTokenService.createSession(testUser)).willReturn(expected);

            LoginResponse response = authService.linkSocialIdentity(1L, request);

            assertThat(response).isSameAs(expected);
            verify(oauthNonceService).consume("google", "server-nonce");
            verify(userIdentityRepository).save(userIdentityCaptor.capture());
            assertThat(userIdentityCaptor.getValue().getUser()).isSameAs(testUser);
            assertThat(userIdentityCaptor.getValue().getIssuer()).isEqualTo(verified.issuer());
            assertThat(userIdentityCaptor.getValue().getSubject()).isEqualTo(verified.subject());
            verify(refreshTokenService).createSession(testUser);
        }

        @Test
        void linkSocialIdentity_authenticatedUserCanLinkDifferentGoogleEmail() {
            VerifiedOAuthIdentity verified = new VerifiedOAuthIdentity(
                    "google", "https://accounts.google.com", "google-link-subject", "other@example.com", null);
            SocialLoginRequest request = new SocialLoginRequest();
            request.setProvider("google");
            request.setIdToken("provider-id-token");
            request.setNonce("server-nonce");
            given(oauthTokenVerifier.verify("google", "provider-id-token", "server-nonce")).willReturn(verified);
            given(userRepository.findByIdForUpdate(1L)).willReturn(Optional.of(testUser));
            given(userIdentityRepository.findByIssuerAndSubject(verified.issuer(), verified.subject()))
                    .willReturn(Optional.empty());

            given(userIdentityRepository.save(any(UserIdentity.class)))
                    .willAnswer(invocation -> invocation.getArgument(0));
            LoginResponse expected = new LoginResponse();
            given(refreshTokenService.createSession(testUser)).willReturn(expected);

            assertThat(authService.linkSocialIdentity(1L, request)).isSameAs(expected);
            verify(userIdentityRepository).save(any(UserIdentity.class));
            verify(refreshTokenService).createSession(testUser);
        }

        @Test
        void linkSocialIdentity_whenDisabledAccountRejectsLink() {
            User disabledUser = User.builder()
                    .id(1L)
                    .username("testuser")
                    .email(testEmail)
                    .password("encoded-password")
                    .enabled(false)
                    .emailVerified(true)
                    .roles(new HashSet<>(Set.of(userRole)))
                    .build();
            VerifiedOAuthIdentity verified = new VerifiedOAuthIdentity(
                    "google", "https://accounts.google.com", "google-link-subject", testEmail, "Test User");
            SocialLoginRequest request = new SocialLoginRequest();
            request.setProvider("google");
            request.setIdToken("provider-id-token");
            request.setNonce("server-nonce");
            given(oauthTokenVerifier.verify("google", "provider-id-token", "server-nonce")).willReturn(verified);
            given(userRepository.findByIdForUpdate(1L)).willReturn(Optional.of(disabledUser));

            assertThatThrownBy(() -> authService.linkSocialIdentity(1L, request))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Your account is disabled");

            verify(userIdentityRepository, never()).save(any(UserIdentity.class));
            verify(refreshTokenService, never()).createSession(any(User.class));
        }

        @Test
        void linkSocialIdentity_whenIdentityBelongsToAnotherUserRejectsLink() {
            User otherUser = User.builder()
                    .id(2L)
                    .username("other")
                    .email(testEmail)
                    .enabled(true)
                    .emailVerified(true)
                    .build();
            VerifiedOAuthIdentity verified = new VerifiedOAuthIdentity(
                    "google", "https://accounts.google.com", "linked-subject", testEmail, "Test User");
            SocialLoginRequest request = new SocialLoginRequest();
            request.setProvider("google");
            request.setIdToken("provider-id-token");
            request.setNonce("server-nonce");
            UserIdentity existingIdentity = UserIdentity.builder()
                    .user(otherUser)
                    .issuer(verified.issuer())
                    .subject(verified.subject())
                    .build();
            given(oauthTokenVerifier.verify("google", "provider-id-token", "server-nonce")).willReturn(verified);
            given(userRepository.findByIdForUpdate(1L)).willReturn(Optional.of(testUser));
            given(userIdentityRepository.findByIssuerAndSubject(verified.issuer(), verified.subject()))
                    .willReturn(Optional.of(existingIdentity));

            assertThatThrownBy(() -> authService.linkSocialIdentity(1L, request))
                    .isInstanceOf(ConflictException.class)
                    .hasMessage("This provider identity is already linked to another account.");

            verify(userIdentityRepository, never()).save(any(UserIdentity.class));
            verify(refreshTokenService, never()).createSession(any(User.class));
        }
    }

    @Nested
    @DisplayName("login() Tests")
    class LoginTests {

        @Test
        @DisplayName("login_whenValidCredentials_returnsLoginResponseWithTokens")
        void login_whenValidCredentials_returnsLoginResponseWithTokens() {
            // Arrange
            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.of(testUser));
            given(passwordEncoder.matches(testPassword, testUser.getPassword())).willReturn(true);
            given(userRepository.recordSuccessfulLogin(eq(1L), any(Instant.class))).willReturn(1);
            LoginResponse expected = new LoginResponse();
            given(refreshTokenService.createSession(testUser)).willReturn(expected);

            // Act
            LoginResponse response = authService.login(validLoginRequest);

            // Assert
            assertThat(response).isSameAs(expected);

            verify(userRepository).recordSuccessfulLogin(eq(1L), any(Instant.class));
            verify(userRepository, never()).save(any(User.class));
            verify(refreshTokenService).createSession(testUser);
            verifyNoMoreInteractions(userRepository, refreshTokenRepository, refreshTokenService,
                    passwordEncoder, modelMapper);
        }

        @Test
        @DisplayName("login_whenEmailNotFound_throwsUnauthorizedAccessException")
        void login_whenEmailNotFound_throwsUnauthorizedAccessException() {
            // Arrange
            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.empty());

            // Act & Assert
            assertThatThrownBy(() -> authService.login(validLoginRequest))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Invalid email or password");

            verify(userRepository).findByEmail(testEmail.toLowerCase());
            verify(passwordEncoder).matches(testPassword, "dummy-password-hash");
            verifyNoMoreInteractions(userRepository, passwordEncoder, refreshTokenService,
                    refreshTokenRepository, modelMapper);
        }

        @Test
        @DisplayName("login_whenUserHasNoLocalPassword_usesDummyHashAndRejectsCredentials")
        void login_whenUserHasNoLocalPassword_usesDummyHashAndRejectsCredentials() {
            User socialOnlyUser = User.builder()
                    .id(2L)
                    .username("social-user")
                    .email(testEmail)
                    .password(null)
                    .enabled(true)
                    .emailVerified(true)
                    .roles(new HashSet<>(Set.of(userRole)))
                    .build();
            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.of(socialOnlyUser));

            assertThatThrownBy(() -> authService.login(validLoginRequest))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Invalid email or password");

            verify(passwordEncoder).matches(testPassword, "dummy-password-hash");
            verify(userRepository, never()).recordSuccessfulLogin(anyLong(), any(Instant.class));
            verify(refreshTokenService, never()).createSession(any(User.class));
        }

        @Test
        @DisplayName("login_whenUserDisabled_throwsUnauthorizedAccessException")
        void login_whenUserDisabled_throwsUnauthorizedAccessException() {
            // Arrange
            User disabledUser = User.builder()
                    .id(1L)
                    .username("testuser")
                    .email(testEmail)
                    .password("encoded-password")
                    .enabled(false)
                    .emailVerified(true)
                    .failedAttempts(0)
                    .lockUntil(null)
                    .lastLoginAttempt(null)
                    .roles(new HashSet<>(Set.of(userRole)))
                    .build();
            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.of(disabledUser));
            given(passwordEncoder.matches(testPassword, disabledUser.getPassword())).willReturn(true);

            // Act & Assert
            assertThatThrownBy(() -> authService.login(validLoginRequest))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Your account is disabled");

            verify(userRepository).findByEmail(testEmail.toLowerCase());
            verify(passwordEncoder).matches(testPassword, disabledUser.getPassword());
            verifyNoMoreInteractions(userRepository, passwordEncoder, refreshTokenService,
                    refreshTokenRepository, modelMapper);
        }

        @Test
        @DisplayName("login_whenAccountLockedAndPasswordCorrect_reportsLockExpiry")
        void login_whenAccountLockedAndPasswordCorrect_reportsLockExpiry() {
            // Arrange
            Instant lockUntil = Instant.now().plusSeconds(300);
            User lockedUser = User.builder()
                    .id(1L)
                    .username("testuser")
                    .email(testEmail)
                    .password("encoded-password")
                    .enabled(true)
                    .emailVerified(true)
                    .failedAttempts(5)
                    .lockUntil(lockUntil)
                    .lastLoginAttempt(null)
                    .roles(new HashSet<>(Set.of(userRole)))
                    .build();
            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.of(lockedUser));
            given(passwordEncoder.matches(testPassword, lockedUser.getPassword())).willReturn(true);

            // Act & Assert
            assertThatThrownBy(() -> authService.login(validLoginRequest))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Your account is temporarily locked until " + lockUntil + " (UTC).");

            verify(userRepository).findByEmail(testEmail.toLowerCase());
            verify(passwordEncoder).matches(testPassword, lockedUser.getPassword());
            verifyNoMoreInteractions(userRepository, passwordEncoder, refreshTokenService,
                    refreshTokenRepository, modelMapper);
        }

        @Test
        @DisplayName("login_whenAccountLockedAndPasswordIncorrect_reportsLockExpiry")
        void login_whenAccountLockedAndPasswordIncorrect_reportsLockExpiry() {
            Instant lockUntil = Instant.now().plusSeconds(300);
            User lockedUser = User.builder()
                    .id(1L)
                    .username("testuser")
                    .email(testEmail)
                    .password("encoded-password")
                    .enabled(true)
                    .emailVerified(true)
                    .failedAttempts(5)
                    .lockUntil(lockUntil)
                    .lastLoginAttempt(null)
                    .roles(new HashSet<>(Set.of(userRole)))
                    .build();
            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.of(lockedUser));
            given(passwordEncoder.matches(testPassword, lockedUser.getPassword())).willReturn(false);

            assertThatThrownBy(() -> authService.login(validLoginRequest))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Your account is temporarily locked until " + lockUntil + " (UTC).");

            verify(userRepository).findByEmail(testEmail.toLowerCase());
            verify(passwordEncoder).matches(testPassword, lockedUser.getPassword());
            verifyNoMoreInteractions(userRepository, passwordEncoder, refreshTokenService,
                    refreshTokenRepository, modelMapper);
        }

        @Test
        @DisplayName("login_whenLockExpired_resetsLockAndAllowsLogin")
        void login_whenLockExpired_resetsLockAndAllowsLogin() {
            // Arrange
            User lockedUser = User.builder()
                    .id(1L)
                    .username("testuser")
                    .email(testEmail)
                    .password("encoded-password")
                    .enabled(true)
                    .emailVerified(true)
                    .failedAttempts(5)
                    .lockUntil(Instant.now().minusSeconds(300))
                    .lastLoginAttempt(null)
                    .roles(new HashSet<>(Set.of(userRole)))
                    .build();
            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.of(lockedUser));
            given(passwordEncoder.matches(testPassword, lockedUser.getPassword())).willReturn(true);
            given(userRepository.recordSuccessfulLogin(eq(1L), any(Instant.class))).willReturn(1);
            given(refreshTokenService.createSession(lockedUser)).willReturn(new LoginResponse());

            // Act
            LoginResponse response = authService.login(validLoginRequest);

            // Assert
            assertThat(response).isNotNull();

            verify(userRepository).resetExpiredLock(eq(1L), any(Instant.class));
            verify(userRepository).recordSuccessfulLogin(eq(1L), any(Instant.class));
            verify(userRepository, never()).save(any(User.class));
        }

        @Test
        @DisplayName("login_whenInvalidPassword_incrementsFailedAttemptsAndTriesToLock")
        void login_whenInvalidPassword_incrementsFailedAttemptsAndTriesToLock() {
            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.of(testUser));
            given(passwordEncoder.matches(testPassword, testUser.getPassword())).willReturn(false);

            assertThatThrownBy(() -> authService.login(validLoginRequest))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Invalid email or password");

            verify(userRepository).incrementFailedAttempts(eq(1L), any(Instant.class));
            verify(userRepository).lockIfTooManyAttempts(eq(1L), eq(5), any(Instant.class));
            verify(userRepository, never()).save(any());
        }

        @Test
        @DisplayName("login_whenEmailHasWhitespaceAndMixedCase_normalizesEmail")
        void login_whenEmailHasWhitespaceAndMixedCase_normalizesEmail() {
            // Arrange
            LoginRequest requestWithWhitespace = new LoginRequest();
            requestWithWhitespace.setEmail("  " + testEmail.toUpperCase() + "  ");
            requestWithWhitespace.setPassword(testPassword);

            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.of(testUser));
            given(passwordEncoder.matches(testPassword, testUser.getPassword())).willReturn(true);
            given(userRepository.recordSuccessfulLogin(eq(1L), any(Instant.class))).willReturn(1);
            given(refreshTokenService.createSession(testUser)).willReturn(new LoginResponse());

            // Act
            authService.login(requestWithWhitespace);

            // Assert
            verify(userRepository).findByEmail(testEmail.toLowerCase());
        }

        @Test
        @DisplayName("login_whenAccountIsDisabledDuringPasswordCheck_doesNotCreateSession")
        void login_whenAccountIsDisabledDuringPasswordCheck_doesNotCreateSession() {
            User disabledUser = User.builder()
                    .id(1L)
                    .email(testEmail)
                    .enabled(false)
                    .emailVerified(true)
                    .build();
            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.of(testUser));
            given(passwordEncoder.matches(testPassword, testUser.getPassword())).willReturn(true);
            given(userRepository.recordSuccessfulLogin(eq(1L), any(Instant.class))).willReturn(0);
            given(userRepository.findById(1L)).willReturn(Optional.of(disabledUser));

            assertThatThrownBy(() -> authService.login(validLoginRequest))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Your account is disabled");

            verify(refreshTokenService, never()).createSession(any(User.class));
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"invalid-email", "test@", "@example.com"})
        @DisplayName("login_whenEmailIsInvalid_throwsUnauthorizedAccessException")
        void login_whenEmailIsInvalid_throwsUnauthorizedAccessException(String invalidEmail) {
            // Arrange
            LoginRequest request = new LoginRequest();
            request.setEmail(invalidEmail);
            request.setPassword(testPassword);

            // Act & Assert
            assertThatThrownBy(() -> authService.login(request))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Invalid email or password");
        }
    }

    @Nested
    @DisplayName("register() Tests")
    class RegisterTests {

        @Test
        @DisplayName("register_whenValidRequest_sendsCodeWithoutCreatingUser")
        void register_whenValidRequest_sendsCodeWithoutCreatingUser() {
            // Arrange
            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.empty());
            given(roleRepository.findByRoleName("USER")).willReturn(Optional.of(userRole));
            given(passwordEncoder.encode(testPassword)).willReturn("encoded-password");

            // Act
            authService.register(validRegisterRequest);

            verify(userRepository, never()).save(any(User.class));
            verify(pendingRegistrationRepository).save(pendingRegistrationCaptor.capture());
            PendingRegistration pendingRegistration = pendingRegistrationCaptor.getValue();
            assertThat(pendingRegistration.getEmail()).isEqualTo(testEmail);
            assertThat(pendingRegistration.getUsername()).isEqualTo("testuser");
            assertThat(pendingRegistration.getPasswordHash()).isEqualTo("encoded-password");
            assertThat(pendingRegistration.getExpiresAt()).isAfter(Instant.now());
            verify(emailVerificationService).issueVerificationCode(pendingRegistration);
        }

        @Test
        @DisplayName("register_whenEmailAlreadyVerified_reportsConflictWithoutChangingAccount")
        void register_whenEmailAlreadyVerified_reportsConflictWithoutChangingAccount() {
            // Arrange
            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.of(testUser));

            // Act & Assert
            assertThatThrownBy(() -> authService.register(validRegisterRequest))
                    .isInstanceOf(ConflictException.class)
                    .hasMessage("This email address is already registered. Please log in or reset your password.");

            verify(userRepository).findByEmail(testEmail.toLowerCase());
            verify(passwordEncoder).encode(testPassword);
            verify(userRepository, never()).save(any());
            verify(emailVerificationService, never()).issueVerificationCode(any(PendingRegistration.class));
            verify(emailVerificationService, never()).resendVerification(any());
            verifyNoMoreInteractions(userRepository, roleRepository, passwordEncoder);
        }

        @Test
        void register_whenEmailInsertRacesWithAnotherRequest_reportsConflict() {
            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.empty());
            given(roleRepository.findByRoleName("USER")).willReturn(Optional.of(userRole));
            given(passwordEncoder.encode(testPassword)).willReturn("encoded-password");
            given(pendingRegistrationRepository.save(any(PendingRegistration.class)))
                    .willThrow(uniqueConstraintViolation("uc_pending_registrations_email"));

            assertThatThrownBy(() -> authService.register(validRegisterRequest))
                    .isInstanceOf(ConflictException.class)
                    .hasMessage("This email address is already registered. Please log in or reset your password.");

            verify(emailVerificationService, never()).issueVerificationCode(any(PendingRegistration.class));
        }

        @Test
        void register_doesNotSuppressUnrelatedDataIntegrityFailures() {
            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.empty());
            given(roleRepository.findByRoleName("USER")).willReturn(Optional.of(userRole));
            given(passwordEncoder.encode(testPassword)).willReturn("encoded-password");
            given(pendingRegistrationRepository.save(any(PendingRegistration.class)))
                    .willThrow(uniqueConstraintViolation("uc_roles_rolename"));

            assertThatThrownBy(() -> authService.register(validRegisterRequest))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        @DisplayName("register_whenUnverifiedEmailExistsPreservesCredentialsAndRequestsVerificationResend")
        void register_whenUnverifiedEmailExistsPreservesCredentialsAndRequestsVerificationResend() {
            // Arrange
            testUser.setEmailVerified(false);
            testUser.setUsername("olduser");
            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.of(testUser));
            // Act
            authService.register(validRegisterRequest);

            // Assert
            verify(userRepository, never()).save(testUser);
            assertThat(testUser.getUsername()).isEqualTo("olduser");
            assertThat(testUser.getPassword()).isEqualTo("encoded-password");
            verify(refreshTokenRepository, never()).revokeAllByUserEmail(any(), any(Instant.class));
            verify(emailVerificationService).resendVerification(any(ResendVerificationRequest.class));
        }

        @Test
        void register_whenPendingEmailExistsResendsCodeWithoutReplacingPendingCredentials() {
            PendingRegistration pending = PendingRegistration.builder()
                    .id(17L)
                    .email(testEmail)
                    .username("original-user")
                    .passwordHash("original-encoded-password")
                    .expiresAt(Instant.now().plusSeconds(3600))
                    .build();
            given(userRepository.findByEmail(testEmail)).willReturn(Optional.empty());
            given(pendingRegistrationRepository.findByEmailForUpdate(testEmail)).willReturn(Optional.of(pending));

            authService.register(validRegisterRequest);

            verify(pendingRegistrationRepository, never()).save(any(PendingRegistration.class));
            assertThat(pending.getUsername()).isEqualTo("original-user");
            assertThat(pending.getPasswordHash()).isEqualTo("original-encoded-password");
            verify(emailVerificationService).resendVerification(any(ResendVerificationRequest.class));
        }

        private DataIntegrityViolationException uniqueConstraintViolation(String constraintName) {
            ConstraintViolationException cause = new ConstraintViolationException(
                    "duplicate key",
                    null,
                    "insert into users",
                    constraintName);
            return new DataIntegrityViolationException("Data integrity violation", cause);
        }

        @Test
        @DisplayName("register_whenDefaultRoleNotFound_throwsNotFoundException")
        void register_whenDefaultRoleNotFound_throwsNotFoundException() {
            // Arrange
            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.empty());
            given(roleRepository.findByRoleName("USER")).willReturn(Optional.empty());

            // Act & Assert
            assertThatThrownBy(() -> authService.register(validRegisterRequest))
                    .isInstanceOf(NotFoundException.class)
                    .hasMessage("Default role User not found");
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"short", "nouppercase1!", "NOLOWERCASE1!", "NoDigits!", "NoSpecialChar1"})
        @DisplayName("register_whenPasswordInvalid_throwsIllegalArgumentException")
        void register_whenPasswordInvalid_throwsIllegalArgumentException(String invalidPassword) {
            // Arrange
            RegisterRequest request = new RegisterRequest();
            request.setUsername("testuser");
            request.setEmail(testEmail);
            request.setPassword(invalidPassword);

            // Act & Assert
            assertThatThrownBy(() -> authService.register(request))
                    .isInstanceOf(BadRequestException.class);

            verifyNoMoreInteractions(userRepository, roleRepository, passwordEncoder, modelMapper);
        }

        @Test
        @DisplayName("register_whenEmailHasWhitespace_normalizesEmail")
        void register_whenEmailHasWhitespace_normalizesEmail() {
            // Arrange
            RegisterRequest requestWithWhitespace = new RegisterRequest();
            requestWithWhitespace.setUsername("testuser");
            requestWithWhitespace.setEmail("  " + testEmail + "  ");
            requestWithWhitespace.setPassword(testPassword);

            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.empty());
            given(roleRepository.findByRoleName("USER")).willReturn(Optional.of(userRole));
            given(passwordEncoder.encode(testPassword)).willReturn("encoded-password");
            // Act
            authService.register(requestWithWhitespace);

            // Assert
            verify(userRepository).findByEmail(testEmail.toLowerCase());
            verify(pendingRegistrationRepository).save(pendingRegistrationCaptor.capture());
            assertThat(pendingRegistrationCaptor.getValue().getEmail()).isEqualTo(testEmail.toLowerCase());
        }
    }

    @Nested
    @DisplayName("refreshToken() Tests")
    class RefreshTokenTests {

        @Test
        @DisplayName("refreshToken_whenValidToken_returnsNewTokens")
        void refreshToken_whenValidToken_returnsNewTokens() {
            // Arrange
            String newAccessToken = "new-access-token";
            String newRefreshToken = "new-refresh-token";
            String hashedNewRefreshToken = TokenHasher.sha256(newRefreshToken);

            Claims claims = org.mockito.Mockito.mock(Claims.class);
            given(claims.getSubject()).willReturn(testEmail);

            given(jwtService.parseRefreshClaims(testRefreshToken)).willReturn(claims);

            RefreshToken storedToken = RefreshToken.builder()
                    .id(1L)
                    .token(hashedRefreshToken)
                    .userEmail(testEmail)
                    .expiryDate(Instant.now().plusSeconds(3600))
                    .revoked(false)
                    .build();

            given(refreshTokenRepository.findByToken(hashedRefreshToken)).willReturn(Optional.of(storedToken));
            given(userRepository.findByEmail(testEmail)).willReturn(Optional.of(testUser));
            given(jwtService.generateRefreshToken(testEmail)).willReturn(newRefreshToken);
            given(jwtService.generateAccessToken(testEmail)).willReturn(newAccessToken);
            given(jwtService.getAccessTokenExpirationSeconds()).willReturn(900L);
            given(jwtService.getRefreshTokenExpirationSeconds()).willReturn(2592000L);
            given(modelMapper.map(any(User.class), eq(UserDTO.class))).willReturn(new UserDTO());
            given(refreshTokenRepository.revokeIfActive(eq(hashedRefreshToken), any(Instant.class), eq(hashedNewRefreshToken)))
                    .willReturn(1);

            // Act
            LoginResponse response = refreshTokenServiceImpl.refreshToken(testRefreshToken);

            // Assert
            assertThat(response).isNotNull();
            assertThat(response.getToken()).isEqualTo(newAccessToken);
            assertThat(response.getRefreshToken()).isEqualTo(newRefreshToken);

            verify(refreshTokenRepository).revokeIfActive(eq(hashedRefreshToken), any(Instant.class), eq(hashedNewRefreshToken));
            verify(refreshTokenRepository).save(refreshTokenCaptor.capture());   // only the NEW token is saved now
            RefreshToken savedNewToken = refreshTokenCaptor.getValue();
            assertThat(savedNewToken.getToken()).isEqualTo(hashedNewRefreshToken);
            assertThat(savedNewToken.getUserEmail()).isEqualTo(testEmail);
            assertThat(savedNewToken.isRevoked()).isFalse();
        }

        @Test
        @DisplayName("refreshToken_whenTokenNotFound_throwsUnauthorizedAccessException")
        void refreshToken_whenTokenNotFound_throwsUnauthorizedAccessException() {
            // Arrange
            Claims claims = org.mockito.Mockito.mock(Claims.class);
            given(claims.getSubject()).willReturn(testEmail);
            given(jwtService.parseRefreshClaims(testRefreshToken)).willReturn(claims);
            given(refreshTokenRepository.findByToken(hashedRefreshToken)).willReturn(Optional.empty());

            // Act & Assert
            assertThatThrownBy(() -> refreshTokenServiceImpl.refreshToken(testRefreshToken))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Invalid refresh token");
        }

        @Test
        @DisplayName("refreshToken_whenTokenSubjectMismatch_throwsUnauthorizedAccessException")
        void refreshToken_whenTokenSubjectMismatch_throwsUnauthorizedAccessException() {
            // Arrange
            Claims claims = org.mockito.Mockito.mock(Claims.class);
            given(claims.getSubject()).willReturn("other@example.com");
            given(jwtService.parseRefreshClaims(testRefreshToken)).willReturn(claims);

            RefreshToken storedToken = RefreshToken.builder()
                    .token(hashedRefreshToken)
                    .userEmail(testEmail)
                    .expiryDate(Instant.now().plusSeconds(3600))
                    .revoked(false)
                    .build();

            given(refreshTokenRepository.findByToken(hashedRefreshToken)).willReturn(Optional.of(storedToken));

            // Act & Assert
            assertThatThrownBy(() -> refreshTokenServiceImpl.refreshToken(testRefreshToken))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Token subject mismatch");
        }
        @Test
        @DisplayName("refreshToken_whenTokenWasJustRotatedByAnotherRequest_preservesOtherSessions")
        void refreshToken_whenTokenWasJustRotatedByAnotherRequest_preservesOtherSessions() {
            Claims claims = org.mockito.Mockito.mock(Claims.class);
            given(claims.getSubject()).willReturn(testEmail);
            given(jwtService.parseRefreshClaims(testRefreshToken)).willReturn(claims);

            RefreshToken storedToken = RefreshToken.builder()
                    .token(hashedRefreshToken)
                    .userEmail(testEmail)
                    .expiryDate(Instant.now().plusSeconds(3600))
                    .revoked(false)
                    .build();
            RefreshToken justRotatedToken = RefreshToken.builder()
                    .token(hashedRefreshToken)
                    .userEmail(testEmail)
                    .expiryDate(Instant.now().plusSeconds(3600))
                    .revoked(true)
                    .revokedDate(Instant.now())
                    .replacedByToken(TokenHasher.sha256("winner-refresh-token"))
                    .build();
            given(refreshTokenRepository.findByToken(hashedRefreshToken))
                    .willReturn(Optional.of(storedToken), Optional.of(justRotatedToken));
            given(userRepository.findByEmail(testEmail)).willReturn(Optional.of(testUser));
            given(jwtService.generateRefreshToken(testEmail)).willReturn("new-refresh-token");
            given(refreshTokenRepository.revokeIfActive(eq(hashedRefreshToken), any(Instant.class), anyString()))
                    .willReturn(0);   // another request won the race

            assertThatThrownBy(() -> refreshTokenServiceImpl.refreshToken(testRefreshToken))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Revoked token reused. Session terminated.");

            verify(refreshTokenRepository, never()).revokeAllByUserEmail(anyString(), any(Instant.class));
            verify(refreshTokenRepository, never()).save(any());
        }

        @Test
        @DisplayName("refreshToken_whenTokenRevoked_revokesAllUserTokensAndThrows")
        void refreshToken_whenTokenRevoked_revokesAllUserTokensAndThrows() {
            // Arrange
            Claims claims = org.mockito.Mockito.mock(Claims.class);
            given(claims.getSubject()).willReturn(testEmail);
            given(jwtService.parseRefreshClaims(testRefreshToken)).willReturn(claims);

            RefreshToken storedToken = RefreshToken.builder()
                    .token(hashedRefreshToken)
                    .userEmail(testEmail)
                    .expiryDate(Instant.now().plusSeconds(3600))
                    .revoked(true)
                    .build();

            given(refreshTokenRepository.findByToken(hashedRefreshToken)).willReturn(Optional.of(storedToken));

            // Act & Assert
            assertThatThrownBy(() -> refreshTokenServiceImpl.refreshToken(testRefreshToken))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Revoked token reused. Session terminated.");

            verify(refreshTokenRepository).revokeAllByUserEmail(eq(testEmail), any(Instant.class));
        }

        @Test
        @DisplayName("refreshToken_whenTokenExpired_throwsUnauthorizedAccessException")
        void refreshToken_whenTokenExpired_throwsUnauthorizedAccessException() {
            // Arrange
            Claims claims = org.mockito.Mockito.mock(Claims.class);
            given(claims.getSubject()).willReturn(testEmail);
            given(jwtService.parseRefreshClaims(testRefreshToken)).willReturn(claims);

            RefreshToken storedToken = RefreshToken.builder()
                    .token(hashedRefreshToken)
                    .userEmail(testEmail)
                    .expiryDate(Instant.now().minusSeconds(3600))
                    .revoked(false)
                    .build();

            given(refreshTokenRepository.findByToken(hashedRefreshToken)).willReturn(Optional.of(storedToken));

            // Act & Assert
            assertThatThrownBy(() -> refreshTokenServiceImpl.refreshToken(testRefreshToken))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Expired refresh token");
        }

        @Test
        @DisplayName("refreshToken_whenUserNotFound_throwsUnauthorizedAccessException")
        void refreshToken_whenUserNotFound_throwsUnauthorizedAccessException() {
            // Arrange
            Claims claims = org.mockito.Mockito.mock(Claims.class);
            given(claims.getSubject()).willReturn(testEmail);
            given(jwtService.parseRefreshClaims(testRefreshToken)).willReturn(claims);

            RefreshToken storedToken = RefreshToken.builder()
                    .token(hashedRefreshToken)
                    .userEmail(testEmail)
                    .expiryDate(Instant.now().plusSeconds(3600))
                    .revoked(false)
                    .build();

            given(refreshTokenRepository.findByToken(hashedRefreshToken)).willReturn(Optional.of(storedToken));
            given(userRepository.findByEmail(testEmail)).willReturn(Optional.empty());

            // Act & Assert
            assertThatThrownBy(() -> refreshTokenServiceImpl.refreshToken(testRefreshToken))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("User not found");
        }

        @Test
        @DisplayName("refreshToken_whenUserDisabled_throwsUnauthorizedAccessException")
        void refreshToken_whenUserDisabled_throwsUnauthorizedAccessException() {
            // Arrange
            Claims claims = org.mockito.Mockito.mock(Claims.class);
            given(claims.getSubject()).willReturn(testEmail);
            given(jwtService.parseRefreshClaims(testRefreshToken)).willReturn(claims);

            RefreshToken storedToken = RefreshToken.builder()
                    .token(hashedRefreshToken)
                    .userEmail(testEmail)
                    .expiryDate(Instant.now().plusSeconds(3600))
                    .revoked(false)
                    .build();

            User disabledUser = User.builder()
                    .id(1L)
                    .username("testuser")
                    .email(testEmail)
                    .password("encoded-password")
                    .enabled(false)
                    .failedAttempts(0)
                    .lockUntil(null)
                    .lastLoginAttempt(null)
                    .roles(new HashSet<>(Set.of(userRole)))
                    .build();
            given(refreshTokenRepository.findByToken(hashedRefreshToken)).willReturn(Optional.of(storedToken));
            given(userRepository.findByEmail(testEmail)).willReturn(Optional.of(disabledUser));

            // Act & Assert
            assertThatThrownBy(() -> refreshTokenServiceImpl.refreshToken(testRefreshToken))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Account is disabled");
        }

        @Test
        @DisplayName("refreshToken_whenJwtException_throwsUnauthorizedAccessException")
        void refreshToken_whenJwtException_throwsUnauthorizedAccessException() {
            // Arrange
            given(jwtService.parseRefreshClaims(testRefreshToken))
                    .willThrow(new JwtException("Invalid token"));

            // Act & Assert
            assertThatThrownBy(() -> refreshTokenServiceImpl.refreshToken(testRefreshToken))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Invalid or expired refresh token");
        }

        @Test
        @DisplayName("refreshToken_whenIllegalArgumentException_throwsUnauthorizedAccessException")
        void refreshToken_whenIllegalArgumentException_throwsUnauthorizedAccessException() {
            // Arrange
            given(jwtService.parseRefreshClaims(testRefreshToken))
                    .willThrow(new IllegalArgumentException("Invalid token"));

            // Act & Assert
            assertThatThrownBy(() -> refreshTokenServiceImpl.refreshToken(testRefreshToken))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Invalid or expired refresh token");
        }
    }

    @Nested
    @DisplayName("logout() Tests")
    class LogoutTests {

        @Test
        @DisplayName("logout_whenValidToken_revokesTokenAndReturnsSuccess")
        void logout_whenValidToken_revokesTokenAndReturnsSuccess() {
            // Arrange
            RefreshToken storedToken = RefreshToken.builder()
                    .id(1L)
                    .token(hashedRefreshToken)
                    .userEmail(testEmail)
                    .expiryDate(Instant.now().plusSeconds(3600))
                    .revoked(false)
                    .build();

            given(refreshTokenRepository.findByToken(hashedRefreshToken)).willReturn(Optional.of(storedToken));

            // Act
            refreshTokenServiceImpl.logout(testRefreshToken);

            // Assert
            verify(refreshTokenRepository).save(refreshTokenCaptor.capture());
            RefreshToken savedToken = refreshTokenCaptor.getValue();
            assertThat(savedToken.isRevoked()).isTrue();
            assertThat(savedToken.getRevokedDate()).isNotNull();
        }

        @Test
        @DisplayName("logout_whenTokenNotFound_throwsUnauthorizedAccessException")
        void logout_whenTokenNotFound_throwsUnauthorizedAccessException() {
            // Arrange
            given(refreshTokenRepository.findByToken(hashedRefreshToken)).willReturn(Optional.empty());

            // Act & Assert
            assertThatThrownBy(() -> refreshTokenServiceImpl.logout(testRefreshToken))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Invalid refresh token");
        }

        @Test
        @DisplayName("logout_whenExceptionThrown_throwsUnauthorizedAccessException")
        void logout_whenExceptionThrown_throwsUnauthorizedAccessException() {
            // Arrange
            given(refreshTokenRepository.findByToken(hashedRefreshToken))
                    .willThrow(new RuntimeException("Database error"));

            // Act & Assert
            assertThatThrownBy(() -> refreshTokenServiceImpl.logout(testRefreshToken))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("Database error");
        }
    }

    @Nested
    @DisplayName("validatePasswordStrength() Tests")
    class ValidatePasswordStrengthTests {

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"short", "1234567", "nouppercase1!", "NOLOWERCASE1!", "NoDigits!", "NoSpecialChar1"})
        @DisplayName("validatePasswordStrength_whenInvalid_throwsIllegalArgumentException")
        void validatePasswordStrength_whenInvalid_throwsIllegalArgumentException(String invalidPassword) {
            RegisterRequest request = new RegisterRequest();
            request.setUsername("testuser");
            request.setEmail(testEmail);
            request.setPassword(invalidPassword);

            // Act & Assert - validation happens before repository lookups
            assertThatThrownBy(() -> authService.register(request))
                    .isInstanceOf(BadRequestException.class);

            verifyNoMoreInteractions(userRepository, roleRepository, passwordEncoder, modelMapper);
        }

        @Test
        @DisplayName("validatePasswordStrength_whenValid_doesNotThrow")
        void validatePasswordStrength_whenValid_doesNotThrow() {
            // Arrange
            String validPassword = "ValidPass123!";
            RegisterRequest request = new RegisterRequest();
            request.setUsername("testuser");
            request.setEmail(testEmail);
            request.setPassword(validPassword);

            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.empty());
            given(roleRepository.findByRoleName("USER")).willReturn(Optional.of(userRole));
            given(passwordEncoder.encode(validPassword)).willReturn("encoded-password");
            // Act
            authService.register(request);
        }
    }

    @Nested
    @DisplayName("Email Verification Tests")
    class EmailVerificationTests {

        @Test
        @DisplayName("login_whenEmailNotVerified_throwsUnauthorizedAccessException")
        void login_whenEmailNotVerified_throwsUnauthorizedAccessException() {
            testUser.setEmailVerified(false);
            given(userRepository.findByEmail(testEmail.toLowerCase())).willReturn(Optional.of(testUser));
            given(passwordEncoder.matches(testPassword, testUser.getPassword())).willReturn(true);

            assertThatThrownBy(() -> authService.login(validLoginRequest))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Please verify your email address before logging in");

            verifyNoMoreInteractions(jwtService, refreshTokenRepository);
        }

        @Test
        @DisplayName("register_issuesVerificationCodeAndPublishesEvent")
        void register_issuesVerificationCodeAndPublishesEvent() {
            given(userRepository.findByEmail(testEmail)).willReturn(Optional.empty());
            given(roleRepository.findByRoleName("USER")).willReturn(Optional.of(userRole));
            given(passwordEncoder.encode(testPassword)).willReturn("encoded-password");
            authService.register(validRegisterRequest);

            ArgumentCaptor<VerificationToken> tokenCaptor = ArgumentCaptor.forClass(VerificationToken.class);
            verify(verificationTokenRepository).supersedeActiveForPendingRegistration(eq(88L), any(Instant.class));
            verify(verificationTokenRepository).save(tokenCaptor.capture());

            ArgumentCaptor<VerificationEmailEvent> eventCaptor = ArgumentCaptor.forClass(VerificationEmailEvent.class);
            verify(eventPublisher).publishEvent(eventCaptor.capture());

            VerificationEmailEvent event = eventCaptor.getValue();
            assertThat(event.email()).isEqualTo(testEmail);
            assertThat(event.code()).matches("\\d{6}");
            assertThat(tokenCaptor.getValue().getTokenHash()).isNotBlank();
            assertThat(tokenCaptor.getValue().getPendingRegistration().getId()).isEqualTo(88L);
            verify(verificationCodeHasher).hashPendingRegistration(88L, event.code());
            verify(userRepository, never()).save(any(User.class));
        }

        @Test
        @DisplayName("verifyEmail_whenValidCode_marksUserVerifiedAndPreservesRegisteredPassword")
        void verifyEmail_whenValidCode_marksUserVerifiedAndPreservesRegisteredPassword() {
            testUser.setEmailVerified(false);
            String code = "123456";
            VerificationToken token = VerificationToken.builder()
                    .id(10L)
                    .user(testUser)
                    .tokenHash(verificationCodeHasher.hash(1L, code))
                    .expiresAt(Instant.now().plusSeconds(180))
                    .createdAt(Instant.now())
                    .attempts(0)
                    .build();

            VerifyEmailRequest request = new VerifyEmailRequest();
            request.setEmail(testEmail);
            request.setCode(code);

            given(userRepository.findByEmail(testEmail)).willReturn(Optional.of(testUser));
            given(verificationTokenRepository.findTopByUserIdOrderByCreatedAtDesc(1L)).willReturn(Optional.of(token));
            given(verificationTokenRepository.incrementAttempts(10L, 5)).willReturn(1);
            given(verificationTokenRepository.markUsed(eq(10L), any(Instant.class))).willReturn(1);
            emailVerificationServiceImpl.verifyEmail(request);

            assertThat(testUser.isEmailVerified()).isTrue();
            assertThat(testUser.getPassword()).isEqualTo("encoded-password");
            verify(verificationTokenRepository).markUsed(eq(10L), any(Instant.class));
            verify(userRepository).save(testUser);
        }

        @Test
        @DisplayName("verifyEmail_whenWrongCode_incrementsAttemptsAndThrows")
        void verifyEmail_whenWrongCode_incrementsAttemptsAndThrows() {
            testUser.setEmailVerified(false);
            VerificationToken token = VerificationToken.builder()
                    .id(10L)
                    .user(testUser)
                    .tokenHash(verificationCodeHasher.hash(1L, "123456"))
                    .expiresAt(Instant.now().plusSeconds(180))
                    .createdAt(Instant.now())
                    .attempts(4)
                    .build();

            VerifyEmailRequest request = new VerifyEmailRequest();
            request.setEmail(testEmail);
            request.setCode("999999");

            given(userRepository.findByEmail(testEmail)).willReturn(Optional.of(testUser));
            given(verificationTokenRepository.findTopByUserIdOrderByCreatedAtDesc(1L)).willReturn(Optional.of(token));
            given(verificationTokenRepository.incrementAttempts(10L, 5)).willReturn(1);

            assertThatThrownBy(() -> emailVerificationServiceImpl.verifyEmail(request))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Invalid or expired verification code");

            assertThat(testUser.isEmailVerified()).isFalse();
            verify(verificationTokenRepository).incrementAttempts(10L, 5);
            verify(verificationTokenRepository, never()).markUsed(any(), any());
            verify(userRepository, never()).save(any());
        }

        @Test
        @DisplayName("verifyEmail_whenAttemptsExhausted_throwsUnauthorizedAccessException")
        void verifyEmail_whenAttemptsExhausted_throwsUnauthorizedAccessException() {
            testUser.setEmailVerified(false);
            VerificationToken token = VerificationToken.builder()
                    .id(10L)
                    .user(testUser)
                    .tokenHash(verificationCodeHasher.hash(1L, "123456"))
                    .expiresAt(Instant.now().plusSeconds(180))
                    .createdAt(Instant.now())
                    .attempts(5)
                    .build();

            VerifyEmailRequest request = new VerifyEmailRequest();
            request.setEmail(testEmail);
            request.setCode("123456");

            given(userRepository.findByEmail(testEmail)).willReturn(Optional.of(testUser));
            given(verificationTokenRepository.findTopByUserIdOrderByCreatedAtDesc(1L)).willReturn(Optional.of(token));
            given(verificationTokenRepository.incrementAttempts(10L, 5)).willReturn(0);

            assertThatThrownBy(() -> emailVerificationServiceImpl.verifyEmail(request))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Invalid or expired verification code");

            assertThat(testUser.isEmailVerified()).isFalse();
            verify(verificationTokenRepository, never()).markUsed(any(), any());
            verify(userRepository, never()).save(any());
        }

        @Test
        @DisplayName("verifyEmail_whenExpiredToken_throwsUnauthorizedAccessException")
        void verifyEmail_whenExpiredToken_throwsUnauthorizedAccessException() {
            testUser.setEmailVerified(false);
            VerificationToken token = VerificationToken.builder()
                    .id(10L)
                    .user(testUser)
                    .tokenHash(verificationCodeHasher.hash(1L, "123456"))
                    .expiresAt(Instant.now().minusSeconds(10))
                    .createdAt(Instant.now().minusSeconds(200))
                    .build();

            VerifyEmailRequest request = new VerifyEmailRequest();
            request.setEmail(testEmail);
            request.setCode("123456");

            given(userRepository.findByEmail(testEmail)).willReturn(Optional.of(testUser));
            given(verificationTokenRepository.findTopByUserIdOrderByCreatedAtDesc(1L)).willReturn(Optional.of(token));

            assertThatThrownBy(() -> emailVerificationServiceImpl.verifyEmail(request))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Invalid or expired verification code");
        }

        @Test
        @DisplayName("verifyEmail_whenAlreadyVerified_throwsConflictException")
        void verifyEmail_whenAlreadyVerified_throwsConflictException() {
            testUser.setEmailVerified(true);
            VerifyEmailRequest request = new VerifyEmailRequest();
            request.setEmail(testEmail);
            request.setCode("123456");

            given(userRepository.findByEmail(testEmail)).willReturn(Optional.of(testUser));

            assertThatThrownBy(() -> emailVerificationServiceImpl.verifyEmail(request))
                    .isInstanceOf(UnauthorizedAccessException.class)
                    .hasMessage("Invalid or expired verification code");
        }

        @Test
        @DisplayName("resendVerification_whenUnverifiedAndOutsideCooldown_issuesNewCode")
        void resendVerification_whenUnverifiedAndOutsideCooldown_issuesNewCode() {
            testUser.setEmailVerified(false);
            VerificationToken oldToken = VerificationToken.builder()
                    .createdAt(Instant.now().minusSeconds(90))
                    .build();

            ResendVerificationRequest request = new ResendVerificationRequest();
            request.setEmail(testEmail);

            given(userRepository.findByEmail(testEmail)).willReturn(Optional.of(testUser));
            given(verificationTokenRepository.findTopByUserIdOrderByCreatedAtDesc(1L)).willReturn(Optional.of(oldToken));
            given(verificationTokenRepository.countByUserIdAndCreatedAtAfter(eq(1L), any(Instant.class))).willReturn(1L);

            emailVerificationServiceImpl.resendVerification(request);

            verify(verificationTokenRepository).supersedeActive(eq(1L), any(Instant.class));
            verify(verificationTokenRepository).save(any(VerificationToken.class));
            verify(eventPublisher).publishEvent(any(VerificationEmailEvent.class));
        }

        @Test
        @DisplayName("resendVerification_whenWithinCooldown_doesNotIssueNewCode")
        void resendVerification_whenWithinCooldown_doesNotIssueNewCode() {
            testUser.setEmailVerified(false);
            VerificationToken recentToken = VerificationToken.builder()
                    .createdAt(Instant.now().minusSeconds(15))
                    .build();

            ResendVerificationRequest request = new ResendVerificationRequest();
            request.setEmail(testEmail);

            given(userRepository.findByEmail(testEmail)).willReturn(Optional.of(testUser));
            given(verificationTokenRepository.findTopByUserIdOrderByCreatedAtDesc(1L)).willReturn(Optional.of(recentToken));

            emailVerificationServiceImpl.resendVerification(request);

            verify(verificationTokenRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        @DisplayName("resendVerification_whenUserNotFound_completesSilently")
        void resendVerification_whenUserNotFound_completesSilently() {
            ResendVerificationRequest request = new ResendVerificationRequest();
            request.setEmail("unknown@example.com");

            given(userRepository.findByEmail("unknown@example.com")).willReturn(Optional.empty());

            emailVerificationServiceImpl.resendVerification(request);

            verify(verificationTokenRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }
    }
}