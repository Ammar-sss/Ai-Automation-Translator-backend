package com.just.AiAutomationTranslater.translatorservice.role.repository;

import com.just.AiAutomationTranslater.translatorservice.role.entity.Role;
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

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        select r
          from Role r
         where upper(r.roleName) in ('ADMIN', 'ROLE_ADMIN')
         order by r.id
        """)
    List<Role> findAdminRolesForUpdate();
}
