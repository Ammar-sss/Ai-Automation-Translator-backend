package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.LoginResponse;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.RefreshToken;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.UserIdentity;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.RefreshTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserIdentityRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.RefreshTokenService;
import com.just.AiAutomationTranslater.translatorservice.common.crypto.TokenHasher;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.security.JwtService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.modelmapper.ModelMapper;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class RefreshTokenServiceImpl implements RefreshTokenService {

    private static final long ROTATION_GRACE_SECONDS = 10;

    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;
    private final UserIdentityRepository userIdentityRepository;
    private final JwtService jwtService;
    private final ModelMapper modelMapper;
    private final MessageSource messageSource;

    @Override
    public LoginResponse createSession(User user) {
        String accessToken = jwtService.generateAccessToken(user.getEmail());
        String refreshToken = jwtService.generateRefreshToken(user.getEmail());
        String hashedRefreshToken = TokenHasher.sha256(refreshToken);
        return buildLoginResponse(hashedRefreshToken, user, refreshToken, accessToken);
    }

    @Override
    @Transactional(noRollbackFor = UnauthorizedAccessException.class)
    public LoginResponse refreshToken(String refreshToken) {
        try {
            Claims claims = jwtService.parseRefreshClaims(refreshToken);
            String emailFromToken = claims.getSubject();
            String hashedToken = TokenHasher.sha256(refreshToken);

            RefreshToken storedToken = refreshTokenRepository.findByToken(hashedToken)
                    .orElseThrow(() -> new UnauthorizedAccessException(message("refresh.token.invalid")));

            if (!storedToken.getUserEmail().equalsIgnoreCase(emailFromToken)) {
                throw new UnauthorizedAccessException(message("refresh.token.subject.mismatch"));
            }

            if (storedToken.isRevoked()) {
                if (shouldRevokeAllSessionsForReusedToken(storedToken, Instant.now())) {
                    refreshTokenRepository.revokeAllByUserEmail(storedToken.getUserEmail(), Instant.now());
                }
                throw new UnauthorizedAccessException(message("refresh.token.revoked.reused"));
            }

            if (storedToken.isExpired()) {
                throw new UnauthorizedAccessException(message("refresh.token.expired"));
            }

            User user = userRepository.findByEmail(storedToken.getUserEmail())
                    .orElseThrow(() -> new UnauthorizedAccessException(message("user.not.found")));

            if (!user.isEnabled()) {
                throw new UnauthorizedAccessException(message("refresh.account.disabled"));
            }

            String newRefreshToken = jwtService.generateRefreshToken(user.getEmail());
            String hashedNewRefreshToken = TokenHasher.sha256(newRefreshToken);

            if (refreshTokenRepository.revokeIfActive(
                    hashedToken, Instant.now(), hashedNewRefreshToken) == 0) {
                RefreshToken latestToken = refreshTokenRepository.findByToken(hashedToken)
                        .orElse(storedToken);
                if (shouldRevokeAllSessionsForReusedToken(latestToken, Instant.now())) {
                    refreshTokenRepository.revokeAllByUserEmail(storedToken.getUserEmail(), Instant.now());
                }
                throw new UnauthorizedAccessException(message("refresh.token.revoked.reused"));
            }

            String newAccessToken = jwtService.generateAccessToken(user.getEmail());
            return buildLoginResponse(hashedNewRefreshToken, user, newRefreshToken, newAccessToken);
        } catch (JwtException | IllegalArgumentException e) {
            log.warn("Malformed or expired refresh JWT: {}", e.getMessage());
            throw new UnauthorizedAccessException(message("refresh.token.invalid.or.expired"));
        }
    }

    private boolean shouldRevokeAllSessionsForReusedToken(RefreshToken token, Instant now) {
        // A logout-revoked token has no replacement; its reuse intentionally revokes all sessions.
        return token.getReplacedByToken() == null
                || token.getRevokedDate() == null
                || !token.getRevokedDate().isAfter(now.minusSeconds(ROTATION_GRACE_SECONDS));
    }

    @Override
    public void logout(String refreshToken) {
        String hashedToken = TokenHasher.sha256(refreshToken);
        RefreshToken storedToken = refreshTokenRepository.findByToken(hashedToken)
                .orElseThrow(() -> new UnauthorizedAccessException(message("refresh.token.invalid")));

        if (storedToken.isRevoked() && storedToken.getReplacedByToken() != null) {
            refreshTokenRepository.revokeAllByUserEmail(storedToken.getUserEmail(), Instant.now());
            return;
        }
        storedToken.setRevoked(true);
        storedToken.setRevokedDate(Instant.now());
        refreshTokenRepository.save(storedToken);
    }

    private LoginResponse buildLoginResponse(
            String hashedRefreshToken,
            User user,
            String refreshToken,
            String accessToken) {
        RefreshToken storedToken = RefreshToken.builder()
                .token(hashedRefreshToken)
                .userEmail(user.getEmail())
                .expiryDate(Instant.now().plusSeconds(jwtService.getRefreshTokenExpirationSeconds()))
                .build();
        refreshTokenRepository.save(storedToken);

        List<String> roles = user.getRoles().stream()
                .map(Role::getRoleName)
                .toList();

        LoginResponse response = new LoginResponse();
        response.setToken(accessToken);
        response.setRefreshToken(refreshToken);
        response.setExpiresIn(jwtService.getAccessTokenExpirationSeconds());
        response.setRefreshExpiresIn(jwtService.getRefreshTokenExpirationSeconds());
        response.setUser(toUserDTO(user));
        response.setRoles(roles);
        return response;
    }

    private UserDTO toUserDTO(User user) {
        return getUserDTO(user, modelMapper, userIdentityRepository);
    }

    @NonNull
    static UserDTO getUserDTO(User user, ModelMapper modelMapper, UserIdentityRepository userIdentityRepository) {
        UserDTO userDTO = modelMapper.map(user, UserDTO.class);
        List<String> linkedProviders = userIdentityRepository.findAllByUser_Id(user.getId()).stream()
                .map(UserIdentity::getIssuer)
                .filter("""
                        https://accounts.google.com"""::equals)
                .map(_ -> "google")
                .distinct()
                .toList();
        userDTO.setEmailVerified(user.isEmailVerified());
        userDTO.setLinkedProviders(linkedProviders);
        userDTO.setGoogleLinked(linkedProviders.contains("google"));
        return userDTO;
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }
}
