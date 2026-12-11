package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.*;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.RefreshToken;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.VerificationToken;
import com.just.AiAutomationTranslater.translatorservice.authuser.event.VerificationEmailEvent;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.RefreshTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.VerificationTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.AuthService;
import com.just.AiAutomationTranslater.translatorservice.exceptions.ConflictException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import com.just.AiAutomationTranslater.translatorservice.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.role.repository.RoleRepository;
import com.just.AiAutomationTranslater.translatorservice.security.JwtService;
import com.just.AiAutomationTranslater.translatorservice.security.TokenHasher;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class AuthServiceImpl implements AuthService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final long RESEND_COOLDOWN_SECONDS = 60;
    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder;
    private final ModelMapper modelMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;

    @Value("${app.verification.code-expiration-minutes:3}")
    private long codeExpirationMinutes;

    @Value("${app.verification.max-attempts:5}")
    private int maxVerificationAttempts;
    private final VerificationTokenRepository verificationTokenRepository;

    private static final String INVALID_CREDENTIALS = "Invalid email or password";

    private String dummyPasswordHash;

    @PostConstruct
    void initDummyHash() {
        // Same encoder, so the same cost: a missing user takes as long as a real one.
        dummyPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    /**
     * Validates password strength.
     * Password must contain at least:
     * - 8 characters
     * - 1 uppercase letter
     * - 1 lowercase letter
     * - 1 digit
     * - 1 special character
     */
    private void validatePasswordStrength(String password) {
        if (password == null || password.length() < 8) {
            throw new IllegalArgumentException("Password must be at least 8 characters long");
        }
        if (!password.matches(".*[A-Z].*")) {
            throw new IllegalArgumentException("Password must contain at least one uppercase letter");
        }
        if (!password.matches(".*[a-z].*")) {
            throw new IllegalArgumentException("Password must contain at least one lowercase letter");
        }
        if (!password.matches(".*\\d.*")) {
            throw new IllegalArgumentException("Password must contain at least one digit");
        }
        if (!password.matches(".*[!@#$%^&*(),.?\":{}|<>].*")) {
            throw new IllegalArgumentException("Password must contain at least one special character");
        }
    }

    private LoginResponse buildRefreshTokenAndLoginResponse(String hashedNewRefreshToken, User user, String newRefreshToken, String newAccessToken) {
        RefreshToken newRefreshTokenEntity = RefreshToken.builder()
                .token(hashedNewRefreshToken)
                .userEmail(user.getEmail())
                .expiryDate(java.time.Instant.now().plusSeconds(jwtService.getRefreshTokenExpirationSeconds()))
                .build(); // replacedByToken will be set when this token is rotated
        refreshTokenRepository.save(newRefreshTokenEntity);

        // Get user roles
        List<String> roles = user.getRoles().stream()
                .map(Role::getRoleName)
                .toList();

        // Convert user to UserDTO
        UserDTO userDTO = modelMapper.map(user, UserDTO.class);

        // Create response
        LoginResponse loginResponse = new LoginResponse();
        loginResponse.setToken(newAccessToken);
        loginResponse.setRefreshToken(newRefreshToken); // Return the plain token to the client
        loginResponse.setExpiresIn(jwtService.getAccessTokenExpirationSeconds());
        loginResponse.setRefreshExpiresIn(jwtService.getRefreshTokenExpirationSeconds());
        loginResponse.setUser(userDTO); // Populate user field
        loginResponse.setRoles(roles);

        return loginResponse;
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public LoginResponse login(LoginRequest loginRequest) {
        Instant now = Instant.now();

        String rawPassword = loginRequest.getPassword() != null ? loginRequest.getPassword() : "";
        String normalizedEmail = loginRequest.getEmail() != null
                ? loginRequest.getEmail().trim().toLowerCase(Locale.ROOT)
                : null;

        User user = normalizedEmail == null
                ? null
                : userRepository.findByEmail(normalizedEmail).orElse(null);

        if (user == null) {
            passwordEncoder.matches(rawPassword, dummyPasswordHash); // equalize timing
            throw new UnauthorizedAccessException(INVALID_CREDENTIALS);
        }

        // Expired lock: reset
        if (user.getLockUntil() != null && !user.getLockUntil().isAfter(now)) {
            userRepository.resetExpiredLock(user.getId(), now);
            user.setLockUntil(null);
            user.setFailedAttempts(0);
        }
        boolean locked = user.getLockUntil() != null;

        // Always pay the hashing cost, locked or not
        boolean passwordOk = passwordEncoder.matches(rawPassword, user.getPassword());

        if (locked) {
            throw new UnauthorizedAccessException(INVALID_CREDENTIALS);
        }

        if (!passwordOk) {
            userRepository.incrementFailedAttempts(user.getId(), now);
            userRepository.lockIfTooManyAttempts(user.getId(), MAX_FAILED_ATTEMPTS, now.plus(LOCK_DURATION));
            throw new UnauthorizedAccessException(INVALID_CREDENTIALS);
        }

        // Password is correct: the caller owns this account, so specific messages are safe now.
        if (!user.isEnabled()) {
            throw new UnauthorizedAccessException("Your account is disabled");
        }
        if (!user.isEmailVerified()) {
            throw new UnauthorizedAccessException("Please verify your email address before logging in");
        }

        user.setFailedAttempts(0);
        user.setLockUntil(null);
        user.setLastLoginAttempt(now);
        userRepository.save(user);

        String accessToken = jwtService.generateAccessToken(user.getEmail());
        String refreshToken = jwtService.generateRefreshToken(user.getEmail());
        String hashedRefreshToken = TokenHasher.sha256(refreshToken);

        return buildRefreshTokenAndLoginResponse(hashedRefreshToken, user, refreshToken, accessToken);
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public UserDTO register(RegisterRequest registerRequest) {
        validatePasswordStrength(registerRequest.getPassword());
        String encodedPassword = passwordEncoder.encode(registerRequest.getPassword()); // slow, no connection held
        return transactionTemplate.execute(_ -> registerInTransaction(registerRequest, encodedPassword));
    }

    @Override
    @Transactional(noRollbackFor = UnauthorizedAccessException.class)
    public LoginResponse refreshToken(String refreshToken) {
        try {
            // 1. Cryptographically verify signature, issuer, and expiry first
            Claims claims = jwtService.parseRefreshClaims(refreshToken);
            String emailFromToken = claims.getSubject();

            // 2. Hash incoming token for DB lookup
            String hashedToken = TokenHasher.sha256(refreshToken);

            RefreshToken storedToken = refreshTokenRepository.findByToken(hashedToken)
                    .orElseThrow(() -> new UnauthorizedAccessException("Invalid refresh token"));

            // 3. Verify user binding
            if (!storedToken.getUserEmail().equalsIgnoreCase(emailFromToken)) {
                throw new UnauthorizedAccessException("Token subject mismatch");
            }

            // 4. Token reuse detection
            if (storedToken.isRevoked()) {
                boolean justRotated = storedToken.getReplacedByToken() != null
                        && storedToken.getRevokedDate() != null
                        && storedToken.getRevokedDate().isAfter(Instant.now().minusSeconds(10));
                if (!justRotated) refreshTokenRepository.revokeAllByUserEmail(storedToken.getUserEmail());
                throw new UnauthorizedAccessException("Revoked token reused. Session terminated.");
            }

            if (storedToken.isExpired()) {
                throw new UnauthorizedAccessException("Expired refresh token");
            }

            User user = userRepository.findByEmail(storedToken.getUserEmail())
                    .orElseThrow(() -> new UnauthorizedAccessException("User not found"));

            if (!user.isEnabled()) {
                throw new UnauthorizedAccessException("Account is disabled");
            }

            // 5. Rotate token: only one concurrent request can flip revoked false -> true
            String newRefreshToken = jwtService.generateRefreshToken(user.getEmail());
            String hashedNewRefreshToken = TokenHasher.sha256(newRefreshToken);

            if (refreshTokenRepository.revokeIfActive(hashedToken, Instant.now(), hashedNewRefreshToken) == 0) {
                // Someone else used this token a moment ago: treat it like reuse
                refreshTokenRepository.revokeAllByUserEmail(storedToken.getUserEmail());
                throw new UnauthorizedAccessException("Revoked token reused. Session terminated.");
            }

            String newAccessToken = jwtService.generateAccessToken(user.getEmail());
            return buildRefreshTokenAndLoginResponse(hashedNewRefreshToken, user, newRefreshToken, newAccessToken);

        } catch (JwtException | IllegalArgumentException e) {
            log.warn("Malformed or expired refresh JWT: {}", e.getMessage());
            throw new UnauthorizedAccessException("Invalid or expired refresh token");
        }
    }

    @Override
    public void logout(String refreshToken) {
        try {
            // Hash the incoming token to search for it in the database
            String hashedToken = TokenHasher.sha256(refreshToken);

            // Find the refresh token in the database
            RefreshToken storedToken = refreshTokenRepository.findByToken(hashedToken)
                    .orElseThrow(() -> new UnauthorizedAccessException("Invalid refresh token"));

            // Revoke the refresh token
            storedToken.setRevoked(true);
            storedToken.setRevokedDate(java.time.Instant.now());
            refreshTokenRepository.save(storedToken);
        } catch (Exception e) {
            // Token is invalid or not found
            throw new UnauthorizedAccessException("Invalid refresh token");
        }
    }

    @Override
    @Transactional(noRollbackFor = UnauthorizedAccessException.class)
    public void verifyEmail(VerifyEmailRequest request) {
        String normalizedEmail = request.getEmail() != null
                ? request.getEmail().trim().toLowerCase(Locale.ROOT)
                : null;

        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new UnauthorizedAccessException("Invalid or expired verification code"));

        if (user.isEmailVerified()) {
            throw new ConflictException("Email is already verified");
        }

        VerificationToken token = verificationTokenRepository.findTopByUserIdOrderByCreatedAtDesc(user.getId())
                .orElseThrow(() -> new UnauthorizedAccessException("Invalid or expired verification code"));

        if (token.isUsed() || token.isExpired()) {
            throw new UnauthorizedAccessException("Invalid or expired verification code");
        }

        // Spend one attempt atomically BEFORE comparing. 0 rows = attempts exhausted
        // or token already consumed by a concurrent request.
        if (verificationTokenRepository.incrementAttempts(token.getId(), maxVerificationAttempts) == 0) {
            throw new UnauthorizedAccessException("Invalid or expired verification code");
        }

        String candidateHash = TokenHasher.sha256(user.getId() + ":" + request.getCode());
        boolean matches = MessageDigest.isEqual(
                candidateHash.getBytes(StandardCharsets.UTF_8),
                token.getTokenHash().getBytes(StandardCharsets.UTF_8));

        if (!matches) {
            throw new UnauthorizedAccessException("Invalid or expired verification code");
        }

        // Only one concurrent request can win this.
        if (verificationTokenRepository.markUsed(token.getId(), Instant.now()) == 0) {
            throw new UnauthorizedAccessException("Invalid or expired verification code");
        }

        user.setEmailVerified(true);
        userRepository.save(user);
    }

    @Override
    public void resendVerification(ResendVerificationRequest request) {
        String normalizedEmail = request.getEmail() != null
                ? request.getEmail().trim().toLowerCase(Locale.ROOT)
                : null;

        if (normalizedEmail == null) {
            return;
        }

        userRepository.findByEmail(normalizedEmail).ifPresent(user -> {
            if (user.isEmailVerified()) {
                return;
            }
            boolean inCooldown = verificationTokenRepository.findTopByUserIdOrderByCreatedAtDesc(user.getId())
                    .map(t -> t.getCreatedAt().isAfter(Instant.now().minusSeconds(RESEND_COOLDOWN_SECONDS)))
                    .orElse(false);

            if (!inCooldown) {
                issueVerificationCode(user);
            }
        });
    }

    @Value("${app.verification.max-codes-per-day:10}")
    private int maxCodesPerDay;

    private boolean isDailyCapReached(User user) {
        long issued = verificationTokenRepository.countByUserIdAndCreatedAtAfter(
                user.getId(), Instant.now().minus(Duration.ofHours(24)));
        return issued >= maxCodesPerDay;
    }

    private void issueVerificationCode(User user) {
        if (isDailyCapReached(user)) {
            log.warn("Verification code cap reached for userId={}", user.getId());
            return; // silent on purpose: keeps resend/register non-enumerating
        }
        verificationTokenRepository.supersedeActive(user.getId(), Instant.now());

        String code = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
        String tokenHash = TokenHasher.sha256(user.getId() + ":" + code);

        VerificationToken verificationToken = VerificationToken.builder()
                .tokenHash(tokenHash)
                .user(user)
                .expiresAt(Instant.now().plus(Duration.ofMinutes(codeExpirationMinutes)))
                .build();
        verificationTokenRepository.save(verificationToken);

        eventPublisher.publishEvent(new VerificationEmailEvent(user.getEmail(), user.getUsername(), code));
    }

    private UserDTO registerInTransaction(RegisterRequest registerRequest, String encodedPassword) {
        String normalizedEmail = registerRequest.getEmail() != null
                ? registerRequest.getEmail().trim().toLowerCase(Locale.ROOT)
                : null;

        Optional<User> existing = userRepository.findByEmail(normalizedEmail);
        if (existing.isPresent()) {
            User user = existing.get();

            if (user.isEmailVerified()) {
                throw new ConflictException("Email already exists");
            }

            if (isDailyCapReached(user)) {
                // Cap reached: change nothing, send nothing. Overwriting credentials while an
                // older code is still valid would let that code bind the new credentials.
                return modelMapper.map(user, UserDTO.class);
            }

            // Unverified = ownership never proven. Latest registration wins, so a
            // squatter's credentials can't survive the real owner signing up.
            user.setUsername(registerRequest.getUsername());
            user.setPassword(encodedPassword);
            user.setFailedAttempts(0);
            user.setLockUntil(null);
            userRepository.save(user);

            refreshTokenRepository.revokeAllByUserEmail(user.getEmail()); // defense in depth
            issueVerificationCode(user); // deletes the old unused code, sends a new one

            return modelMapper.map(user, UserDTO.class);
        }

        Role role = roleRepository.findByRoleName("USER")
                .orElseThrow(() -> new NotFoundException("Default role User not found"));

        User newUser = User.builder()
                .username(registerRequest.getUsername())
                .email(normalizedEmail)
                .password(encodedPassword)
                .roles(new HashSet<>(Set.of(role)))
                .failedAttempts(0)
                .lockUntil(null)
                .lastLoginAttempt(null)
                .build();

        userRepository.save(newUser);
        issueVerificationCode(newUser);

        return modelMapper.map(newUser, UserDTO.class);
    }
}