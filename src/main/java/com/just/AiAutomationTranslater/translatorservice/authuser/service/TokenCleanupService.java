package com.just.AiAutomationTranslater.translatorservice.authuser.service;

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
 * Service for cleaning up expired refresh tokens.
 * Runs daily to remove tokens that are no longer needed.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TokenCleanupService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final VerificationTokenRepository verificationTokenRepository;

    /**
     * Deletes expired refresh tokens and expired/used verification tokens from the database.
     * Runs every day at 2:00 AM.
     */
    @Transactional
    @Scheduled(cron = "0 0 2 * * *")
    public void deleteExpiredTokens() {
        Instant now = Instant.now();
        long deletedRefreshCount = refreshTokenRepository.deleteByExpiryDateBefore(now);
        // TokenCleanupService
        long deletedVerificationCount =
                verificationTokenRepository.deleteOlderThan(now.minus(Duration.ofHours(25)));
        if (deletedRefreshCount > 0 || deletedVerificationCount > 0) {
            log.info("Cleaned up {} expired refresh tokens and {} expired/used verification tokens",
                    deletedRefreshCount, deletedVerificationCount);
        }
    }
}