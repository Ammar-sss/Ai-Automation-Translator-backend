package com.just.AiAutomationTranslater.translatorservice.authuser.repository;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {
    Optional<RefreshToken> findByToken(String token);

    @Modifying
    @Query("update RefreshToken t set t.revoked = true, t.revokedDate = :now where t.userEmail = :email and t.revoked = false")
    void revokeAllByUserEmail(@Param("email") String email, @Param("now") Instant now);

    @Modifying
    @Query("delete from RefreshToken t where t.expiryDate < :expiryDate")
    int deleteByExpiryDateBefore(Instant expiryDate);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
        update RefreshToken t
           set t.revoked = true, t.revokedDate = :now, t.replacedByToken = :replacedBy
         where t.token = :token and t.revoked = false
        """)
    int revokeIfActive(@Param("token") String token,
                       @Param("now") Instant now,
                       @Param("replacedBy") String replacedBy);

    @Modifying
    @Query("delete from RefreshToken t where t.userEmail = :email")
    void deleteByUserEmail(@Param("email") String email);
}