package com.just.AiAutomationTranslater.translatorservice.role.service;

import com.just.AiAutomationTranslater.translatorservice.role.dto.RoleDTO;

import java.util.List;

public interface RoleService {

    RoleDTO createRole(RoleDTO roleDTO);
    RoleDTO updateRole(Long id, RoleDTO roleDTO);
    void deleteRole(Long id);
    RoleDTO getRoleById(Long id);
    RoleDTO getRoleByName(String name);
    List<RoleDTO> getAllRoles();
}
