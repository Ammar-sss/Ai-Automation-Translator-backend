package com.just.AiAutomationTranslater.translatorservice.authuser.repository;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.PasswordResetToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long> {

    Optional<PasswordResetToken> findTopByUserIdOrderByCreatedAtDesc(Long userId);

    @Modifying(flushAutomatically = true)
    @Query("update PasswordResetToken t set t.usedAt = :now " +
            "where t.user.id = :userId and t.usedAt is null")
    void supersedeActive(@Param("userId") Long userId, @Param("now") Instant now);

    long countByUserIdAndCreatedAtAfter(Long userId, Instant since);

    @Modifying
    @Query("delete from PasswordResetToken t where t.expiresAt < :cutoff")
    int deleteExpiredBefore(@Param("cutoff") Instant cutoff);

    @Modifying(flushAutomatically = true)
    @Query("""
        update PasswordResetToken t
           set t.attempts = t.attempts + 1
         where t.id = :id
           and t.usedAt is null
           and t.expiresAt > :now
           and t.attempts < :max
        """)
    int incrementAttempts(@Param("id") Long id, @Param("max") int max, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("""
        update PasswordResetToken t
           set t.usedAt = :now
         where t.id = :id
           and t.usedAt is null
           and t.expiresAt > :now
        """)
    int markUsed(@Param("id") Long id, @Param("now") Instant now);
}