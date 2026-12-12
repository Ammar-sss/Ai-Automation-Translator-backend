package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.LoginRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.LoginResponse;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.RegisterRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.RefreshTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.AuthService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.EmailVerificationService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.RefreshTokenService;
import com.just.AiAutomationTranslater.translatorservice.exceptions.BadRequestException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import com.just.AiAutomationTranslater.translatorservice.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.role.repository.RoleRepository;
import jakarta.annotation.PostConstruct;
import org.hibernate.exception.ConstraintViolationException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional
public class AuthServiceImpl implements AuthService {

    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailVerificationService emailVerificationService;
    private final RefreshTokenService refreshTokenService;
    private final TransactionTemplate transactionTemplate;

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
            throw new BadRequestException("Password must be at least 8 characters long");
        }
        if (!password.matches(".*[A-Z].*")) {
            throw new BadRequestException("Password must contain at least one uppercase letter");
        }
        if (!password.matches(".*[a-z].*")) {
            throw new BadRequestException("Password must contain at least one lowercase letter");
        }
        if (!password.matches(".*\\d.*")) {
            throw new BadRequestException("Password must contain at least one digit");
        }
        if (!password.matches(".*[!@#$%^&*(),.?\":{}|<>].*")) {
            throw new BadRequestException("Password must contain at least one special character");
        }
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

        return transactionTemplate.execute(_ -> {
            if (userRepository.recordSuccessfulLogin(user.getId(), now) == 0) {
                User currentUser = userRepository.findById(user.getId()).orElse(null);
                if (currentUser == null) {
                    throw new UnauthorizedAccessException(INVALID_CREDENTIALS);
                }
                if (!currentUser.isEnabled()) {
                    throw new UnauthorizedAccessException("Your account is disabled");
                }
                if (!currentUser.isEmailVerified()) {
                    throw new UnauthorizedAccessException("Please verify your email address before logging in");
                }
                throw new UnauthorizedAccessException(INVALID_CREDENTIALS);
            }

            return refreshTokenService.createSession(user);
        });
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void register(RegisterRequest registerRequest) {
        validatePasswordStrength(registerRequest.getPassword());
        String encodedPassword = passwordEncoder.encode(registerRequest.getPassword()); // slow, no connection held
        try {
            transactionTemplate.execute(_ -> {
                registerInTransaction(registerRequest, encodedPassword);
                return null;
            });
        } catch (DataIntegrityViolationException ex) {
            if (!isEmailUniquenessViolation(ex)) {
                throw ex;
            }
        }
    }

    private boolean isEmailUniquenessViolation(DataIntegrityViolationException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && "uc_users_email".equals(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }

    private void registerInTransaction(RegisterRequest registerRequest, String encodedPassword) {
        String normalizedEmail = registerRequest.getEmail() != null
                ? registerRequest.getEmail().trim().toLowerCase(Locale.ROOT)
                : null;

        Optional<User> existing = userRepository.findByEmail(normalizedEmail);
        if (existing.isPresent()) {
            User user = existing.get();

            if (user.isEmailVerified()) {
                return;
            }

            if (emailVerificationService.isDailyCapReached(user)) {
                // Cap reached: change nothing, send nothing. Overwriting credentials while an
                // older code is still valid would let that code bind the new credentials.
                return;
            }

            // Unverified = ownership never proven. Latest registration wins, so a
            // squatter's credentials can't survive the real owner signing up.
            user.setUsername(registerRequest.getUsername());
            user.setPassword(encodedPassword);
            user.setFailedAttempts(0);
            user.setLockUntil(null);
            userRepository.save(user);

            refreshTokenRepository.revokeAllByUserEmail(user.getEmail(), Instant.now()); // defense in depth
            emailVerificationService.issueVerificationCode(user);

            return;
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

        User savedUser = userRepository.save(newUser);
        emailVerificationService.issueVerificationCode(savedUser);
    }
}