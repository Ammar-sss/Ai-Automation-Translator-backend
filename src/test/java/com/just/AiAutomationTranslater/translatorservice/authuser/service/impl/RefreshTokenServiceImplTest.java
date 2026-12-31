package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.LoginResponse;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.RefreshToken;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.UserIdentity;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.RefreshTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserIdentityRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.common.crypto.TokenHasher;
import com.just.AiAutomationTranslater.translatorservice.security.JwtService;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.modelmapper.ModelMapper;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceImplTest {

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserIdentityRepository userIdentityRepository;

    @Mock
    private JwtService jwtService;

    @Mock
    private ModelMapper modelMapper;

    @Spy
    private ResourceBundleMessageSource messageSource = messageSource();

    @InjectMocks
    private RefreshTokenServiceImpl refreshTokenService;

    private static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        return messageSource;
    }

    @Test
    void createSession_persistsHashedRefreshTokenAndReturnsBothTokens() {
        User user = user();
        UserDTO userDTO = new UserDTO();
        given(jwtService.generateAccessToken("user@example.com")).willReturn("access-token");
        given(jwtService.generateRefreshToken("user@example.com")).willReturn("refresh-token");
        given(jwtService.getAccessTokenExpirationSeconds()).willReturn(900L);
        given(jwtService.getRefreshTokenExpirationSeconds()).willReturn(3600L);
        given(modelMapper.map(user, UserDTO.class)).willReturn(userDTO);
        ArgumentCaptor<RefreshToken> tokenCaptor = ArgumentCaptor.forClass(RefreshToken.class);

        LoginResponse response = refreshTokenService.createSession(user);

        verify(refreshTokenRepository).save(tokenCaptor.capture());
        assertThat(tokenCaptor.getValue().getToken()).isEqualTo(TokenHasher.sha256("refresh-token"));
        assertThat(tokenCaptor.getValue().getUserEmail()).isEqualTo("user@example.com");
        assertThat(tokenCaptor.getValue().getExpiryDate()).isAfter(Instant.now());
        assertThat(response.getToken()).isEqualTo("access-token");
        assertThat(response.getRefreshToken()).isEqualTo("refresh-token");
        assertThat(response.getExpiresIn()).isEqualTo(900L);
        assertThat(response.getRefreshExpiresIn()).isEqualTo(3600L);
        assertThat(response.getUser()).isSameAs(userDTO);
        assertThat(response.getRoles()).containsExactly("ROLE_USER");
    }

    @Test
    void createSession_includesVerifiedEmailAndPersistedGoogleLinkStatus() {
        User user = user();
        user.setEmailVerified(true);
        UserIdentity googleIdentity = UserIdentity.builder()
                .user(user)
                .issuer("https://accounts.google.com")
                .subject("google-subject")
                .build();
        UserDTO userDTO = new UserDTO();
        given(jwtService.generateAccessToken("user@example.com")).willReturn("access-token");
        given(jwtService.generateRefreshToken("user@example.com")).willReturn("refresh-token");
        given(jwtService.getAccessTokenExpirationSeconds()).willReturn(900L);
        given(jwtService.getRefreshTokenExpirationSeconds()).willReturn(3600L);
        given(modelMapper.map(user, UserDTO.class)).willReturn(userDTO);
        given(userIdentityRepository.findAllByUser_Id(7L)).willReturn(List.of(googleIdentity));

        LoginResponse response = refreshTokenService.createSession(user);

        assertThat(response.getUser().isEmailVerified()).isTrue();
        assertThat(response.getUser().isGoogleLinked()).isTrue();
        assertThat(response.getUser().getLinkedProviders()).containsExactly("google");
    }

    @Test
    void refreshToken_whenTokenIsActiveRotatesStoredTokenAndReturnsNewSession() {
        String oldToken = "old-refresh-token";
        User user = user();
        Claims claims = mock(Claims.class);
        RefreshToken storedToken = RefreshToken.builder()
                .token(TokenHasher.sha256(oldToken))
                .userEmail("user@example.com")
                .expiryDate(Instant.now().plusSeconds(600))
                .build();
        UserDTO userDTO = new UserDTO();
        given(jwtService.parseRefreshClaims(oldToken)).willReturn(claims);
        given(claims.getSubject()).willReturn("USER@example.com");
        given(refreshTokenRepository.findByToken(TokenHasher.sha256(oldToken)))
                .willReturn(Optional.of(storedToken));
        given(userRepository.findByEmail("user@example.com")).willReturn(Optional.of(user));
        given(jwtService.generateRefreshToken("user@example.com")).willReturn("new-refresh-token");
        given(refreshTokenRepository.revokeIfActive(
                eq(TokenHasher.sha256(oldToken)), any(Instant.class), eq(TokenHasher.sha256("new-refresh-token"))))
                .willReturn(1);
        given(jwtService.generateAccessToken("user@example.com")).willReturn("new-access-token");
        given(jwtService.getAccessTokenExpirationSeconds()).willReturn(900L);
        given(jwtService.getRefreshTokenExpirationSeconds()).willReturn(3600L);
        given(modelMapper.map(user, UserDTO.class)).willReturn(userDTO);
        ArgumentCaptor<RefreshToken> newTokenCaptor = ArgumentCaptor.forClass(RefreshToken.class);

        LoginResponse response = refreshTokenService.refreshToken(oldToken);

        verify(refreshTokenRepository).revokeIfActive(
                eq(TokenHasher.sha256(oldToken)), any(Instant.class), eq(TokenHasher.sha256("new-refresh-token")));
        verify(refreshTokenRepository).save(newTokenCaptor.capture());
        assertThat(newTokenCaptor.getValue().getToken()).isEqualTo(TokenHasher.sha256("new-refresh-token"));
        assertThat(response.getToken()).isEqualTo("new-access-token");
        assertThat(response.getRefreshToken()).isEqualTo("new-refresh-token");
        assertThat(response.getUser()).isSameAs(userDTO);
    }

    @Test
    void refreshToken_whenConcurrentRequestAlreadyRotatedToken_doesNotRevokeOtherSessions() {
        String oldToken = "old-refresh-token";
        Claims claims = mock(Claims.class);
        RefreshToken activeToken = RefreshToken.builder()
                .token(TokenHasher.sha256(oldToken))
                .userEmail("user@example.com")
                .expiryDate(Instant.now().plusSeconds(600))
                .build();
        RefreshToken recentlyRotatedToken = RefreshToken.builder()
                .token(TokenHasher.sha256(oldToken))
                .userEmail("user@example.com")
                .expiryDate(Instant.now().plusSeconds(600))
                .revoked(true)
                .revokedDate(Instant.now())
                .replacedByToken(TokenHasher.sha256("winner-refresh-token"))
                .build();
        given(jwtService.parseRefreshClaims(oldToken)).willReturn(claims);
        given(claims.getSubject()).willReturn("user@example.com");
        given(refreshTokenRepository.findByToken(TokenHasher.sha256(oldToken)))
                .willReturn(Optional.of(activeToken), Optional.of(recentlyRotatedToken));
        given(userRepository.findByEmail("user@example.com")).willReturn(Optional.of(user()));
        given(jwtService.generateRefreshToken("user@example.com")).willReturn("loser-refresh-token");
        given(refreshTokenRepository.revokeIfActive(
                eq(TokenHasher.sha256(oldToken)), any(Instant.class), eq(TokenHasher.sha256("loser-refresh-token"))))
                .willReturn(0);

        assertThatThrownBy(() -> refreshTokenService.refreshToken(oldToken))
                .isInstanceOf(UnauthorizedAccessException.class)
                .hasMessage("Revoked token reused. Session terminated.");

        verify(refreshTokenRepository, never()).revokeAllByUserEmail(anyString(), any(Instant.class));
        verify(refreshTokenRepository, never()).save(any(RefreshToken.class));
    }

    @Test
    @DisplayName("Parallel refresh requests produce one rotation and preserve the winning session")
    void refreshToken_parallelRequestsHaveOneWinnerWithoutRevokingSessions() throws Exception {
        String oldToken = "parallel-refresh-token";
        String hashedOldToken = TokenHasher.sha256(oldToken);
        Claims claims = mock(Claims.class);
        RefreshToken activeToken = RefreshToken.builder()
                .token(hashedOldToken)
                .userEmail("user@example.com")
                .expiryDate(Instant.now().plusSeconds(600))
                .build();
        AtomicReference<RefreshToken> storedToken = new AtomicReference<>(activeToken);
        AtomicInteger generatedTokenCount = new AtomicInteger();
        CyclicBarrier rotationBarrier = new CyclicBarrier(2);

        given(jwtService.parseRefreshClaims(oldToken)).willReturn(claims);
        given(claims.getSubject()).willReturn("user@example.com");
        given(refreshTokenRepository.findByToken(hashedOldToken))
                .willAnswer(invocation -> Optional.of(storedToken.get()));
        given(userRepository.findByEmail("user@example.com")).willReturn(Optional.of(user()));
        given(jwtService.generateRefreshToken("user@example.com"))
                .willAnswer(invocation -> "parallel-replacement-" + generatedTokenCount.incrementAndGet());
        given(jwtService.generateAccessToken("user@example.com")).willReturn("parallel-access-token");
        given(jwtService.getAccessTokenExpirationSeconds()).willReturn(900L);
        given(jwtService.getRefreshTokenExpirationSeconds()).willReturn(3600L);
        given(modelMapper.map(any(User.class), eq(UserDTO.class))).willReturn(new UserDTO());
        given(refreshTokenRepository.revokeIfActive(eq(hashedOldToken), any(Instant.class), anyString()))
                .willAnswer(invocation -> {
                    rotationBarrier.await(5, TimeUnit.SECONDS);
                    RefreshToken rotatedToken = RefreshToken.builder()
                            .token(hashedOldToken)
                            .userEmail("user@example.com")
                            .expiryDate(Instant.now().plusSeconds(600))
                            .revoked(true)
                            .revokedDate(Instant.now())
                            .replacedByToken(invocation.getArgument(2))
                            .build();
                    return storedToken.compareAndSet(activeToken, rotatedToken) ? 1 : 0;
                });

        int successfulRotations = 0;
        int rejectedRaces = 0;
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            List<Future<LoginResponse>> requests = List.of(
                    executor.submit(() -> refreshTokenService.refreshToken(oldToken)),
                    executor.submit(() -> refreshTokenService.refreshToken(oldToken)));

            for (Future<LoginResponse> request : requests) {
                try {
                    assertThat(request.get(10, TimeUnit.SECONDS)).isNotNull();
                    successfulRotations++;
                } catch (ExecutionException exception) {
                    assertThat(exception.getCause()).isInstanceOf(UnauthorizedAccessException.class);
                    rejectedRaces++;
                }
            }
        }

        assertThat(successfulRotations).isEqualTo(1);
        assertThat(rejectedRaces).isEqualTo(1);
        assertThat(storedToken.get().isRevoked()).isTrue();
        assertThat(storedToken.get().getReplacedByToken()).isIn(
                TokenHasher.sha256("parallel-replacement-1"),
                TokenHasher.sha256("parallel-replacement-2"));
        verify(refreshTokenRepository, times(2))
                .revokeIfActive(eq(hashedOldToken), any(Instant.class), anyString());
        verify(refreshTokenRepository, never()).revokeAllByUserEmail(anyString(), any(Instant.class));
    }

    @Test
    void refreshToken_whenConcurrentRotationWasOutsideGraceWindow_revokesAllSessions() {
        String oldToken = "old-refresh-token";
        Claims claims = mock(Claims.class);
        RefreshToken activeToken = RefreshToken.builder()
                .token(TokenHasher.sha256(oldToken))
                .userEmail("user@example.com")
                .expiryDate(Instant.now().plusSeconds(600))
                .build();
        RefreshToken staleRotatedToken = RefreshToken.builder()
                .token(TokenHasher.sha256(oldToken))
                .userEmail("user@example.com")
                .expiryDate(Instant.now().plusSeconds(600))
                .revoked(true)
                .revokedDate(Instant.now().minusSeconds(30))
                .replacedByToken(TokenHasher.sha256("winner-refresh-token"))
                .build();
        given(jwtService.parseRefreshClaims(oldToken)).willReturn(claims);
        given(claims.getSubject()).willReturn("user@example.com");
        given(refreshTokenRepository.findByToken(TokenHasher.sha256(oldToken)))
                .willReturn(Optional.of(activeToken), Optional.of(staleRotatedToken));
        given(userRepository.findByEmail("user@example.com")).willReturn(Optional.of(user()));
        given(jwtService.generateRefreshToken("user@example.com")).willReturn("loser-refresh-token");
        given(refreshTokenRepository.revokeIfActive(
                eq(TokenHasher.sha256(oldToken)), any(Instant.class), eq(TokenHasher.sha256("loser-refresh-token"))))
                .willReturn(0);

        assertThatThrownBy(() -> refreshTokenService.refreshToken(oldToken))
                .isInstanceOf(UnauthorizedAccessException.class);

        verify(refreshTokenRepository).revokeAllByUserEmail(eq("user@example.com"), any(Instant.class));
    }

    @Test
    void refreshToken_whenLoggedOutTokenIsReusedRevokesAllSessions() {
        String oldToken = "logged-out-refresh-token";
        Claims claims = mock(Claims.class);
        RefreshToken loggedOutToken = RefreshToken.builder()
                .token(TokenHasher.sha256(oldToken))
                .userEmail("user@example.com")
                .expiryDate(Instant.now().plusSeconds(600))
                .revoked(true)
                .revokedDate(Instant.now())
                .build();
        given(jwtService.parseRefreshClaims(oldToken)).willReturn(claims);
        given(claims.getSubject()).willReturn("user@example.com");
        given(refreshTokenRepository.findByToken(TokenHasher.sha256(oldToken)))
                .willReturn(Optional.of(loggedOutToken));

        assertThatThrownBy(() -> refreshTokenService.refreshToken(oldToken))
                .isInstanceOf(UnauthorizedAccessException.class)
                .hasMessage("Revoked token reused. Session terminated.");

        verify(refreshTokenRepository).revokeAllByUserEmail(eq("user@example.com"), any(Instant.class));
    }

    @Test
    void refreshToken_whenStoredTokenIsExpired_rejectsWithoutCreatingReplacement() {
        String refreshToken = "expired-refresh-token";
        Claims claims = mock(Claims.class);
        RefreshToken storedToken = RefreshToken.builder()
                .token(TokenHasher.sha256(refreshToken))
                .userEmail("user@example.com")
                .expiryDate(Instant.now().minusSeconds(1))
                .build();
        given(jwtService.parseRefreshClaims(refreshToken)).willReturn(claims);
        given(claims.getSubject()).willReturn("user@example.com");
        given(refreshTokenRepository.findByToken(TokenHasher.sha256(refreshToken)))
                .willReturn(Optional.of(storedToken));

        assertThatThrownBy(() -> refreshTokenService.refreshToken(refreshToken))
                .isInstanceOf(UnauthorizedAccessException.class)
                .hasMessage("Expired refresh token");

        verify(userRepository, never()).findByEmail(anyString());
        verify(refreshTokenRepository, never()).save(any(RefreshToken.class));
    }

    @Test
    void refreshToken_whenJwtIsMalformed_rejectsToken() {
        given(jwtService.parseRefreshClaims("malformed-token"))
                .willThrow(new IllegalArgumentException("Malformed JWT"));

        assertThatThrownBy(() -> refreshTokenService.refreshToken("malformed-token"))
                .isInstanceOf(UnauthorizedAccessException.class)
                .hasMessage("Invalid or expired refresh token");

        verify(refreshTokenRepository, never()).findByToken(anyString());
    }

    @Test
    void logout_whenTokenExistsRevokesAndPersistsIt() {
        String refreshToken = "refresh-token";
        RefreshToken storedToken = RefreshToken.builder()
                .token(TokenHasher.sha256(refreshToken))
                .userEmail("user@example.com")
                .expiryDate(Instant.now().plusSeconds(600))
                .build();
        given(refreshTokenRepository.findByToken(TokenHasher.sha256(refreshToken)))
                .willReturn(Optional.of(storedToken));

        refreshTokenService.logout(refreshToken);

        assertThat(storedToken.isRevoked()).isTrue();
        assertThat(storedToken.getRevokedDate()).isNotNull();
        verify(refreshTokenRepository).save(storedToken);
    }

    @Test
    void logout_whenTokenIsUnknown_rejectsRequest() {
        given(refreshTokenRepository.findByToken(TokenHasher.sha256("unknown-token")))
                .willReturn(Optional.empty());

        assertThatThrownBy(() -> refreshTokenService.logout("unknown-token"))
                .isInstanceOf(UnauthorizedAccessException.class)
                .hasMessage("Invalid refresh token");

        verify(refreshTokenRepository, never()).save(any(RefreshToken.class));
    }

    @Test
    void logout_whenRepositoryFails_propagatesDatabaseFailure() {
        DataAccessResourceFailureException databaseFailure =
                new DataAccessResourceFailureException("Database unavailable");
        given(refreshTokenRepository.findByToken(TokenHasher.sha256("refresh-token")))
                .willThrow(databaseFailure);

        assertThatThrownBy(() -> refreshTokenService.logout("refresh-token"))
                .isSameAs(databaseFailure)
                .isNotInstanceOf(UnauthorizedAccessException.class);
    }

    private User user() {
        return User.builder()
                .id(7L)
                .email("user@example.com")
                .username("test-user")
                .roles(Set.of(Role.builder().roleName("ROLE_USER").build()))
                .build();
    }
}