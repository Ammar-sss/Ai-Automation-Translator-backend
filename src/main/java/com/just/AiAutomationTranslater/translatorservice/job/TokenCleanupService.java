package com.just.AiAutomationTranslater.translatorservice.job;

import com.just.AiAutomationTranslater.translatorservice.authuser.repository.PasswordResetTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.PendingRegistrationRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.RefreshTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.VerificationTokenRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

/**
 * Service for cleaning up expired authentication tokens.
 * Runs daily to remove tokens that are no longer needed.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TokenCleanupService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final VerificationTokenRepository verificationTokenRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final PendingRegistrationRepository pendingRegistrationRepository;

    /**
     * Deletes expired refresh, verification, and password reset tokens from the database.
     * Runs every day at 2:00 AM.
     */
    @Transactional
    @Scheduled(cron = "0 0 2 * * *")
    public void deleteExpiredTokens() {
        Instant now = Instant.now();
        long deletedRefreshCount = refreshTokenRepository.deleteByExpiryDateBefore(now);
        long deletedVerificationCount =
                verificationTokenRepository.deleteExpiredBefore(now.minus(Duration.ofHours(24)));
        long deletedPasswordResetCount =
                passwordResetTokenRepository.deleteExpiredBefore(now.minus(Duration.ofHours(24)));
        int deletedPendingRegistrationCount = pendingRegistrationRepository.deleteExpiredBefore(now);
        if (deletedRefreshCount > 0 || deletedVerificationCount > 0 || deletedPasswordResetCount > 0
                || deletedPendingRegistrationCount > 0) {
            log.info("Cleaned up {} expired refresh tokens, {} expired/used verification tokens, " +
                            "{} expired password reset tokens, and {} expired pending registrations",
                    deletedRefreshCount, deletedVerificationCount, deletedPasswordResetCount,
                    deletedPendingRegistrationCount);
        }
    }
}