package com.just.AiAutomationTranslater.translatorservice.authuser.repository;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User,Long> {
    Optional<User> findByUsername(String username);

    @EntityGraph(attributePaths = "roles")
    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    boolean existsByRoles_Id(Long roleId);

    @Query("""
        select count(distinct u.id)
          from User u join u.roles r
         where r.id in :roleIds and u.enabled = true
        """)
    long countEnabledUsersWithAnyRole(@Param("roleIds") List<Long> roleIds);

    @Transactional
    @Modifying
    @Query("""
        update User u
           set u.failedAttempts = 0, u.lockUntil = null
         where u.id = :id and u.lockUntil is not null and u.lockUntil <= :now
        """)
    int resetExpiredLock(@Param("id") Long id, @Param("now") Instant now);

    @Transactional
    @Modifying
    @Query("""
        update User u
           set u.failedAttempts = u.failedAttempts + 1, u.lastLoginAttempt = :now
         where u.id = :id
        """)
    int incrementFailedAttempts(@Param("id") Long id, @Param("now") Instant now);

    @Transactional
    @Modifying
    @Query("""
        update User u
           set u.lockUntil = :lockUntil
         where u.id = :id and u.failedAttempts >= :max and u.lockUntil is null
        """)
    int lockIfTooManyAttempts(@Param("id") Long id, @Param("max") int max, @Param("lockUntil") Instant lockUntil);

    // One DELETE; the DB cascades to user_roles, terms (and their children) and verification_tokens.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from User u where u.id = :id")
    void deleteUserById(@Param("id") Long id);
}
