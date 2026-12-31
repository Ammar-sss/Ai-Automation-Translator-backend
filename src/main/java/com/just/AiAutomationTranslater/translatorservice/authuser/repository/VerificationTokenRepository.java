package com.just.AiAutomationTranslater.translatorservice.authuser.repository;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.VerificationToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface VerificationTokenRepository extends JpaRepository<VerificationToken, Long> {

    Optional<VerificationToken> findTopByUserIdOrderByCreatedAtDesc(Long userId);

    Optional<VerificationToken> findTopByPendingRegistrationIdOrderByCreatedAtDesc(Long pendingRegistrationId);

    @Modifying(flushAutomatically = true)
    @Query("update VerificationToken t set t.usedAt = :now " +
            "where t.user.id = :userId and t.usedAt is null")
    void supersedeActive(@Param("userId") Long userId, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("update VerificationToken t set t.usedAt = :now " +
            "where t.pendingRegistration.id = :pendingRegistrationId and t.usedAt is null")
    void supersedeActiveForPendingRegistration(
            @Param("pendingRegistrationId") Long pendingRegistrationId, @Param("now") Instant now);

    long countByUserIdAndCreatedAtAfter(Long userId, Instant since);

    long countByPendingRegistrationIdAndCreatedAtAfter(Long pendingRegistrationId, Instant since);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from VerificationToken t where t.pendingRegistration.id = :pendingRegistrationId")
    int deleteByPendingRegistrationId(@Param("pendingRegistrationId") Long pendingRegistrationId);

    @Modifying
    @Query("delete from VerificationToken t where t.expiresAt < :cutoff")
    int deleteExpiredBefore(@Param("cutoff") Instant cutoff);

    @Modifying(flushAutomatically = true)
    @Query("""
        update VerificationToken t
           set t.attempts = t.attempts + 1
         where t.id = :id
           and t.usedAt is null
           and t.attempts < :max
        """)
    int incrementAttempts(@Param("id") Long id, @Param("max") int max);

    @Modifying(flushAutomatically = true)
    @Query("""
        update VerificationToken t
           set t.usedAt = :now
         where t.id = :id
           and t.usedAt is null
        """)
    int markUsed(@Param("id") Long id, @Param("now") Instant now);
}