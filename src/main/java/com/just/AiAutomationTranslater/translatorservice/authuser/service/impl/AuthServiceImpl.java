package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.LoginRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.LoginResponse;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.RegisterRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.ResendVerificationRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.SocialLoginRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.SocialNonceResponse;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.VerifiedOAuthIdentity;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.UserIdentity;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.PendingRegistration;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserIdentityRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.PendingRegistrationRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.VerificationTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.security.PasswordPolicy;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.AuthService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.EmailVerificationService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.OAuthTokenVerifier;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.RefreshTokenService;
import com.just.AiAutomationTranslater.translatorservice.common.EmailNormalizer;
import com.just.AiAutomationTranslater.translatorservice.exceptions.ConflictException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.AccountLinkRequiredException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.RoleNames;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.repository.RoleRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.beans.factory.annotation.Value;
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
public class AuthServiceImpl implements AuthService {

    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private final UserRepository userRepository;
    private final PendingRegistrationRepository pendingRegistrationRepository;
    private final VerificationTokenRepository verificationTokenRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailVerificationService emailVerificationService;
    private final RefreshTokenService refreshTokenService;
    private final UserIdentityRepository userIdentityRepository;
    private final OAuthTokenVerifier oauthTokenVerifier;
    private final OAuthNonceService oauthNonceService;
    private final TransactionTemplate transactionTemplate;
    private final MessageSource messageSource;

    private static final String INVALID_CREDENTIALS_KEY = "auth.invalid.credentials";

    private String dummyPasswordHash;

    @Value("${app.verification.pending-registration-expiration-hours:24}")
    private long pendingRegistrationExpirationHours;

    @PostConstruct
    void initDummyHash() {
        // Same encoder, so the same cost: a missing user takes as long as a real one.
        dummyPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public LoginResponse login(LoginRequest loginRequest) {
        Instant now = Instant.now();

        String rawPassword = loginRequest.getPassword() != null ? loginRequest.getPassword() : "";
        String normalizedEmail = EmailNormalizer.normalize(loginRequest.getEmail());

        User user = normalizedEmail == null
                ? null
                : userRepository.findByEmail(normalizedEmail).orElse(null);

        if (user == null) {
            passwordEncoder.matches(rawPassword, dummyPasswordHash); // equalize timing
            throw new UnauthorizedAccessException(message(INVALID_CREDENTIALS_KEY));
        }

        // Expired lock: reset
        if (user.getLockUntil() != null && !user.getLockUntil().isAfter(now)) {
            userRepository.resetExpiredLock(user.getId(), now);
            user.setLockUntil(null);
            user.setFailedAttempts(0);
        }
        boolean locked = user.getLockUntil() != null;

        // Always pay the hashing cost, including for social-only accounts.
        String encodedPassword = user.getPassword();
        boolean passwordOk = passwordEncoder.matches(
                rawPassword, encodedPassword == null ? dummyPasswordHash : encodedPassword)
                && encodedPassword != null;

        if (locked) {
            throw new UnauthorizedAccessException(message(
                    "auth.account.locked.until", user.getLockUntil().toString()));
        }

        if (!passwordOk) {
            userRepository.incrementFailedAttempts(user.getId(), now);
            userRepository.lockIfTooManyAttempts(user.getId(), MAX_FAILED_ATTEMPTS, now.plus(LOCK_DURATION));
            throw new UnauthorizedAccessException(message(INVALID_CREDENTIALS_KEY));
        }

        // Password is correct: the caller owns this account, so specific messages are safe now.
        if (!user.isEnabled()) {
            throw new UnauthorizedAccessException(message("auth.account.disabled"));
        }
        if (!user.isEmailVerified()) {
            throw new UnauthorizedAccessException(message("auth.email.verification.required"));
        }

        return transactionTemplate.execute(_ -> {
            if (userRepository.recordSuccessfulLogin(user.getId(), now) == 0) {
                User currentUser = userRepository.findById(user.getId()).orElse(null);
                if (currentUser == null) {
                    throw new UnauthorizedAccessException(message(INVALID_CREDENTIALS_KEY));
                }
                if (!currentUser.isEnabled()) {
                    throw new UnauthorizedAccessException(message("auth.account.disabled"));
                }
                if (!currentUser.isEmailVerified()) {
                    throw new UnauthorizedAccessException(message("auth.email.verification.required"));
                }
                throw new UnauthorizedAccessException(message(INVALID_CREDENTIALS_KEY));
            }

            return refreshTokenService.createSession(user);
        });
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public SocialNonceResponse issueSocialNonce(String provider) {
        return new SocialNonceResponse(
                oauthNonceService.issue(provider), OAuthNonceService.NONCE_TTL_SECONDS);
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public LoginResponse socialLogin(SocialLoginRequest request) {
        var verifiedIdentity = oauthTokenVerifier.verify(
                request.getProvider(), request.getIdToken(), request.getNonce());
        oauthNonceService.consume(verifiedIdentity.provider(), request.getNonce());

        try {
            return transactionTemplate.execute(_ -> resolveSocialIdentity(verifiedIdentity));
        } catch (DataIntegrityViolationException exception) {
            return transactionTemplate.execute(_ -> recoverSocialIdentityRace(verifiedIdentity, exception));
        }
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public LoginResponse linkSocialIdentity(Long currentUserId, SocialLoginRequest request) {
        VerifiedOAuthIdentity verifiedIdentity = oauthTokenVerifier.verify(
                request.getProvider(), request.getIdToken(), request.getNonce());
        oauthNonceService.consume(verifiedIdentity.provider(), request.getNonce());
        try {
            return transactionTemplate.execute(_ -> linkIdentityInTransaction(currentUserId, verifiedIdentity));
        } catch (DataIntegrityViolationException exception) {
            return transactionTemplate.execute(_ -> recoverSocialLinkRace(currentUserId, verifiedIdentity, exception));
        }
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void register(RegisterRequest registerRequest) {
        PasswordPolicy.validate(registerRequest.getPassword());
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
            throw new ConflictException(message("auth.email.already.registered"));
        }
    }

    private LoginResponse resolveSocialIdentity(
            com.just.AiAutomationTranslater.translatorservice.authuser.dto.VerifiedOAuthIdentity identity) {
        Optional<UserIdentity> existingIdentity = userIdentityRepository
                .findByIssuerAndSubject(identity.issuer(), identity.subject());
        if (existingIdentity.isPresent()) {
            return createSocialSession(existingIdentity.get().getUser());
        }

        String normalizedEmail = EmailNormalizer.normalize(identity.email());
        if (userRepository.findByEmail(normalizedEmail).isPresent()) {
            throw new AccountLinkRequiredException(message("auth.social.account.link.required"));
        }

        Role role = roleRepository.findByRoleName(RoleNames.USER)
                .orElseThrow(() -> new NotFoundException(message("auth.default.role.not.found")));
        User newUser = User.builder()
                .username(socialUsername(identity, normalizedEmail))
                .email(normalizedEmail)
                .password(null)
                .roles(new HashSet<>(Set.of(role)))
                .enabled(true)
                .emailVerified(true)
                .build();
        User savedUser = userRepository.save(newUser);
        userIdentityRepository.save(UserIdentity.builder()
                .user(savedUser)
                .issuer(identity.issuer())
                .subject(identity.subject())
                .build());
        return createSocialSession(savedUser);
    }

    private LoginResponse recoverSocialIdentityRace(
            com.just.AiAutomationTranslater.translatorservice.authuser.dto.VerifiedOAuthIdentity identity,
            DataIntegrityViolationException exception) {
        Optional<UserIdentity> existingIdentity = userIdentityRepository
                .findByIssuerAndSubject(identity.issuer(), identity.subject());
        if (existingIdentity.isPresent()) {
            return createSocialSession(existingIdentity.get().getUser());
        }
        String normalizedEmail = EmailNormalizer.normalize(identity.email());
        if (userRepository.findByEmail(normalizedEmail).isPresent()) {
            throw new AccountLinkRequiredException(message("auth.social.account.link.required"));
        }
        throw exception;
    }

    private LoginResponse createSocialSession(User user) {
        if (!user.isEnabled()) {
            throw new UnauthorizedAccessException(message("auth.account.disabled"));
        }
        if (!user.isEmailVerified()) {
            throw new UnauthorizedAccessException(message("auth.email.verification.required"));
        }
        return refreshTokenService.createSession(user);
    }

    private LoginResponse linkIdentityInTransaction(Long userId, VerifiedOAuthIdentity identity) {
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));
        ensureAccountCanReceiveSocialSession(user);

        Optional<UserIdentity> existingIdentity = userIdentityRepository
                .findByIssuerAndSubject(identity.issuer(), identity.subject());
        if (existingIdentity.isPresent()) {
            if (Objects.equals(existingIdentity.get().getUser().getId(), userId)) {
                return refreshTokenService.createSession(user);
            }
            throw new ConflictException(message("auth.social.identity.already.linked"));
        }

        userIdentityRepository.save(UserIdentity.builder()
                .user(user)
                .issuer(identity.issuer())
                .subject(identity.subject())
                .build());
        return refreshTokenService.createSession(user);
    }

    private LoginResponse recoverSocialLinkRace(
            Long userId, VerifiedOAuthIdentity identity, DataIntegrityViolationException exception) {
        Optional<UserIdentity> existingIdentity = userIdentityRepository
                .findByIssuerAndSubject(identity.issuer(), identity.subject());
        if (existingIdentity.isPresent()) {
            if (Objects.equals(existingIdentity.get().getUser().getId(), userId)) {
                User user = existingIdentity.get().getUser();
                ensureAccountCanReceiveSocialSession(user);
                return refreshTokenService.createSession(user);
            }
            throw new ConflictException(message("auth.social.identity.already.linked"));
        }
        throw exception;
    }

    private void ensureAccountCanReceiveSocialSession(User user) {
        if (!user.isEnabled()) {
            throw new UnauthorizedAccessException(message("auth.account.disabled"));
        }
        if (!user.isEmailVerified()) {
            throw new UnauthorizedAccessException(message("auth.email.verification.required"));
        }
    }

    private String socialUsername(
            com.just.AiAutomationTranslater.translatorservice.authuser.dto.VerifiedOAuthIdentity identity,
            String email) {
        String candidate = identity.name();
        if (candidate == null || candidate.isBlank()) {
            candidate = email.substring(0, email.indexOf('@'));
        }
        candidate = candidate.trim().replaceAll("[^\\p{L}\\p{M}\\p{N} _'-]", "_");
        if (candidate.isBlank()) {
            candidate = "user";
        }
        int end = candidate.offsetByCodePoints(0, Math.min(50, candidate.codePointCount(0, candidate.length())));
        return candidate.substring(0, end);
    }

    private boolean isEmailUniquenessViolation(DataIntegrityViolationException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && ("uc_users_email".equals(violation.getConstraintName())
                    || "uc_pending_registrations_email".equals(violation.getConstraintName()))) {
                return true;
            }
        }
        return false;
    }

    private void registerInTransaction(RegisterRequest registerRequest, String encodedPassword) {
        String normalizedEmail = EmailNormalizer.normalize(registerRequest.getEmail());

        Optional<User> existing = userRepository.findByEmail(normalizedEmail);
        if (existing.isPresent()) {
            User user = existing.get();

            if (user.isEmailVerified()) {
                throw new ConflictException(message("auth.email.already.registered"));
            }

            ResendVerificationRequest resendRequest = new ResendVerificationRequest();
            resendRequest.setEmail(normalizedEmail);
            emailVerificationService.resendVerification(resendRequest);
            return;
        }

        Optional<PendingRegistration> existingPending =
                pendingRegistrationRepository.findByEmailForUpdate(normalizedEmail);
        if (existingPending.isPresent()) {
            PendingRegistration pendingRegistration = existingPending.get();
            if (!pendingRegistration.isExpired()) {
                ResendVerificationRequest resendRequest = new ResendVerificationRequest();
                resendRequest.setEmail(normalizedEmail);
                emailVerificationService.resendVerification(resendRequest);
                return;
            }
            verificationTokenRepository.deleteByPendingRegistrationId(pendingRegistration.getId());
            pendingRegistrationRepository.delete(pendingRegistration);
            pendingRegistrationRepository.flush();
        }

        roleRepository.findByRoleName(RoleNames.USER)
                .orElseThrow(() -> new NotFoundException(message("auth.default.role.not.found")));

        PendingRegistration pendingRegistration = PendingRegistration.builder()
                .username(registerRequest.getUsername())
                .email(normalizedEmail)
                .passwordHash(encodedPassword)
                .expiresAt(Instant.now().plus(Duration.ofHours(pendingRegistrationExpirationHours)))
                .build();

        PendingRegistration savedRegistration = pendingRegistrationRepository.save(pendingRegistration);
        emailVerificationService.issueVerificationCode(savedRegistration);
    }

    private String message(String code, Object... arguments) {
        return messageSource.getMessage(code, arguments, LocaleContextHolder.getLocale());
    }
}