package com.just.AiAutomationTranslater.translatorservice.role.service.impl;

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
    private final ModelMapper modelMapper;

    @Override
    @Transactional
    public RoleDTO createRole(RoleDTO roleDTO) {

        log.info("Create role: {}", roleDTO.getRoleName());

        if (roleRepository.existsByRoleName(roleDTO.getRoleName())) {
            throw new ConflictException("Role already exists");
        }

        Role newRole = modelMapper.map(roleDTO, Role.class);
        newRole.setId(null);
        newRole = roleRepository.save(newRole);

        return modelMapper.map(newRole, RoleDTO.class);
    }

    @Override
    @Transactional
    public RoleDTO updateRole(Long id, RoleDTO roleDTO) {

        log.info("Update role: {}", roleDTO.getRoleName());

        Role existingRole = roleRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Role not found"));

        roleRepository.findByRoleName(roleDTO.getRoleName())
                .filter(role -> !role.getId().equals(id))
                .ifPresent(_ -> {
                    throw new ConflictException("Role name already exists");
                });

        existingRole.setRoleName(roleDTO.getRoleName());
        Role saved = roleRepository.save(existingRole);
        return modelMapper.map(saved, RoleDTO.class);
    }

    @Override
    @Transactional
    public void deleteRole(Long id) {

        log.info("delete by id: {}", id);

        Role currentRole = roleRepository.findById(id).orElseThrow(() -> new NotFoundException("Role Not Found"));

        String name = currentRole.getRoleName();
        if ("USER".equalsIgnoreCase(name) || "ADMIN".equalsIgnoreCase(name)) {
            throw new ConflictException("System roles (ADMIN, USER) cannot be deleted");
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
