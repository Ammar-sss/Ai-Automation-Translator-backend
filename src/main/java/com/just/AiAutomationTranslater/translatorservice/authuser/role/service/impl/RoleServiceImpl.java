package com.just.AiAutomationTranslater.translatorservice.authuser.role.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.role.RoleNames;
import com.just.AiAutomationTranslater.translatorservice.exceptions.ConflictException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.dto.RoleDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.repository.RoleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class RoleServiceImpl {

    private final RoleRepository roleRepository;
    private final ModelMapper modelMapper;
    private final MessageSource messageSource;

    private static boolean isSystemRole(String name) {
        String canonicalName = RoleNames.canonicalize(name);
        return RoleNames.USER.equals(canonicalName) || RoleNames.ADMIN.equals(canonicalName);
    }

    private String canonicalRoleName(String name) {
        String canonicalName = RoleNames.canonicalize(name);
        if (canonicalName.isBlank()) {
            throw new ConflictException(message("role.name.already.exists"));
        }
        return canonicalName;
    }

    @Transactional
    public RoleDTO createRole(RoleDTO roleDTO) {
        String roleName = canonicalRoleName(roleDTO.getRoleName());
        log.info("Create role requested");

        if (isSystemRole(roleName) || roleRepository.existsByRoleName(roleName)) {
            throw new ConflictException(message("role.already.exists"));
        }

        Role newRole = modelMapper.map(roleDTO, Role.class);
        newRole.setId(null);
        newRole.setRoleName(roleName);
        newRole = roleRepository.save(newRole);

        return modelMapper.map(newRole, RoleDTO.class);
    }

    @Transactional
    public RoleDTO updateRole(Long id, RoleDTO roleDTO) {
        String roleName = canonicalRoleName(roleDTO.getRoleName());
        log.info("Update role requested");

        Role existingRole = roleRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(message("role.not.found")));

        if (isSystemRole(existingRole.getRoleName())
                && !RoleNames.canonicalize(existingRole.getRoleName()).equals(roleName)) {
            throw new ConflictException(message("role.system.cannot.rename"));
        }

        if (isSystemRole(roleName) && !isSystemRole(existingRole.getRoleName())) {
            throw new ConflictException(message("role.system.name.reserved"));
        }

        roleRepository.findByRoleName(roleName)
                .filter(role -> !role.getId().equals(id))
                .ifPresent(_ -> {
                    throw new ConflictException(message("role.name.already.exists"));
                });

        existingRole.setRoleName(roleName);
        Role saved = roleRepository.save(existingRole);
        return modelMapper.map(saved, RoleDTO.class);
    }

    @Transactional
    public void deleteRole(Long id) {

        log.info("delete by id: {}", id);

        Role currentRole = roleRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(message("role.not.found")));

        if (isSystemRole(currentRole.getRoleName())) {
            throw new ConflictException(message("role.system.cannot.delete"));
        }

        if (roleRepository.existsAssignedRole(currentRole.getId())) {
            throw new ConflictException(message("role.assigned.cannot.delete"));
        }

        roleRepository.delete(currentRole);
    }

    public RoleDTO getRoleById(Long id) {

        log.info("get role by id: {}", id);

        Role role = roleRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(message("role.not.found")));

        return modelMapper.map(role, RoleDTO.class);
    }

    public RoleDTO getRoleByName(String name) {
        Role role = roleRepository.findByRoleName(canonicalRoleName(name))
                .orElseThrow(() -> new NotFoundException(message("role.not.found")));

        return modelMapper.map(role, RoleDTO.class);
    }

    public List<RoleDTO> getAllRoles() {

        log.info("get all roles");

        List<Role> roles = roleRepository.findAll();

        return roles.stream()
                .map(role -> modelMapper.map(role, RoleDTO.class))
                .toList();
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }
}
