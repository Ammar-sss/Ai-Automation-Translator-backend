package com.just.AiAutomationTranslater.translatorservice.role.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.exceptions.ConflictException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import com.just.AiAutomationTranslater.translatorservice.role.dto.RoleDTO;
import com.just.AiAutomationTranslater.translatorservice.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.role.repository.RoleRepository;
import com.just.AiAutomationTranslater.translatorservice.role.service.RoleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class RoleServiceImpl implements RoleService {

    private final RoleRepository roleRepository;
    private final UserRepository userRepository;
    private final ModelMapper modelMapper;

    private static boolean isSystemRole(String name) {
        return "USER".equalsIgnoreCase(name)
                || "ADMIN".equalsIgnoreCase(name)
                || "ROLE_USER".equalsIgnoreCase(name)
                || "ROLE_ADMIN".equalsIgnoreCase(name);
    }

    @Override
    @Transactional
    public RoleDTO createRole(RoleDTO roleDTO) {
        String roleName = roleDTO.getRoleName().trim();
        log.info("Create role: {}", roleName);

        if (isSystemRole(roleName) || roleRepository.existsByRoleName(roleName)) {
            throw new ConflictException("Role already exists");
        }

        Role newRole = modelMapper.map(roleDTO, Role.class);
        newRole.setId(null);
        newRole.setRoleName(roleName);
        newRole = roleRepository.save(newRole);

        return modelMapper.map(newRole, RoleDTO.class);
    }

    @Override
    @Transactional
    public RoleDTO updateRole(Long id, RoleDTO roleDTO) {
        String roleName = roleDTO.getRoleName().trim();
        log.info("Update role: {}", roleName);

        Role existingRole = roleRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Role not found"));

        if (isSystemRole(existingRole.getRoleName())
                && !existingRole.getRoleName().equals(roleName)) {
            throw new ConflictException("System roles cannot be renamed");
        }

        if (isSystemRole(roleName) && !isSystemRole(existingRole.getRoleName())) {
            throw new ConflictException("System role names are reserved");
        }

        roleRepository.findByRoleName(roleName)
                .filter(role -> !role.getId().equals(id))
                .ifPresent(_ -> {
                    throw new ConflictException("Role name already exists");
                });

        existingRole.setRoleName(roleName);
        Role saved = roleRepository.save(existingRole);
        return modelMapper.map(saved, RoleDTO.class);
    }

    @Override
    @Transactional
    public void deleteRole(Long id) {

        log.info("delete by id: {}", id);

        Role currentRole = roleRepository.findById(id).orElseThrow(() -> new NotFoundException("Role Not Found"));

        if (isSystemRole(currentRole.getRoleName())) {
            throw new ConflictException("System roles cannot be deleted");
        }

        if (userRepository.existsByRoles_Id(currentRole.getId())) {
            throw new ConflictException("Role assigned to users cannot be deleted");
        }

        roleRepository.delete(currentRole);
    }

    @Override
    public RoleDTO getRoleById(Long id) {

        log.info("get role by id: {}", id);

        Role role = roleRepository.findById(id).orElseThrow(() -> new NotFoundException("Role Not Found"));

        return modelMapper.map(role, RoleDTO.class);
    }

    @Override
    public RoleDTO getRoleByName(String name) {

        log.info("get role by role name: {}", name);

        Role role = roleRepository.findByRoleName(name).orElseThrow(() -> new NotFoundException("Role Not Found"));

        return modelMapper.map(role, RoleDTO.class);
    }

    @Override
    public List<RoleDTO> getAllRoles() {

        log.info("get all roles");

        List<Role> roles = roleRepository.findAll();

        return roles.stream()
                .map(role -> modelMapper.map(role, RoleDTO.class))
                .toList();
    }
}
