package com.just.AiAutomationTranslater.translatorservice.authuser.role.repository;

import com.just.AiAutomationTranslater.translatorservice.authuser.role.entity.Role;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RoleRepository extends JpaRepository<Role,Long> {
    Optional<Role> findByRoleName(String roleName);

    boolean existsByRoleName(String roleName);

    @Query("""
        select r
          from Role r
         where upper(r.roleName) in :roleNames
         order by r.id
        """)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Role> findRolesByNamesForUpdate(@Param("roleNames") List<String> roleNames);

    @Query(value = "select count(*) > 0 from user_roles where role_id = :roleId", nativeQuery = true)
    boolean existsAssignedRole(@Param("roleId") Long roleId);
}
