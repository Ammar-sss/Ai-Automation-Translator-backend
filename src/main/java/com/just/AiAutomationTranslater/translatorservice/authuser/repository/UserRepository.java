package com.just.AiAutomationTranslater.translatorservice.authuser.repository;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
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

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);

    @EntityGraph(attributePaths = "roles")
    Optional<User> findByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.email = :email")
    Optional<User> findByEmailForUpdate(@Param("email") String email);

    @EntityGraph(attributePaths = "roles")
    Optional<User> findByEmailIgnoreCase(String email);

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
    void resetExpiredLock(@Param("id") Long id, @Param("now") Instant now);

    @Transactional
    @Modifying
    @Query("""
        update User u
           set u.failedAttempts = u.failedAttempts + 1, u.lastLoginAttempt = :now
         where u.id = :id
        """)
    void incrementFailedAttempts(@Param("id") Long id, @Param("now") Instant now);

    @Transactional
    @Modifying
    @Query("""
        update User u
           set u.lockUntil = :lockUntil
         where u.id = :id and u.failedAttempts >= :max and u.lockUntil is null
        """)
    void lockIfTooManyAttempts(@Param("id") Long id, @Param("max") int max, @Param("lockUntil") Instant lockUntil);

    @Modifying
    @Query("""
        update User u
           set u.failedAttempts = 0, u.lockUntil = null, u.lastLoginAttempt = :now
         where u.id = :id and u.enabled = true and u.emailVerified = true
        """)
    int recordSuccessfulLogin(@Param("id") Long id, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update User u set u.enabled = true where u.id = :id and u.enabled = false")
    int enableIfDisabled(@Param("id") Long id);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update User u set u.enabled = false where u.id = :id and u.enabled = true")
    int disableIfEnabled(@Param("id") Long id);

    // One DELETE; the DB cascades to user_roles, terms (and their children), and auth tokens.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from User u where u.id = :id")
    void deleteUserById(@Param("id") Long id);
}
