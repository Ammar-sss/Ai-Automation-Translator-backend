package com.just.AiAutomationTranslater.translatorservice.authuser.role.controller;

import com.just.AiAutomationTranslater.translatorservice.common.web.ApiPaths;
import com.just.AiAutomationTranslater.translatorservice.common.web.Response;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.dto.RoleDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.service.impl.RoleServiceImpl;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping(ApiPaths.ROLES)
@RequiredArgsConstructor
@PreAuthorize("hasRole(T(com.just.AiAutomationTranslater.translatorservice.authuser.role.RoleNames).ADMIN)")
public class RoleController {

    private final RoleServiceImpl roleService;
    private final MessageSource messageSource;

    @PostMapping
    public ResponseEntity<Response<RoleDTO>> createRole(@Valid @RequestBody RoleDTO roleDTO) {
        RoleDTO result = roleService.createRole(roleDTO);
        return ResponseEntity.status(201).body(Response.created(result, message("role.created")));
    }

    @PutMapping(ApiPaths.Roles.ROLE_ID_PATH)
    public ResponseEntity<Response<RoleDTO>> updateRole(@PathVariable Long id, @Valid @RequestBody RoleDTO roleDTO) {
        RoleDTO result = roleService.updateRole(id, roleDTO);
        return ResponseEntity.ok(Response.ok(result, message("role.updated")));
    }

    @DeleteMapping(ApiPaths.Roles.ROLE_ID_PATH)
    public ResponseEntity<Response<Void>> deleteRole(@PathVariable Long id) {
        roleService.deleteRole(id);
        return ResponseEntity.ok(Response.message(200, message("role.deleted")));
    }

    @GetMapping(ApiPaths.Roles.ROLE_ID_PATH)
    public ResponseEntity<Response<RoleDTO>> getRoleById(@PathVariable Long id) {
        RoleDTO result = roleService.getRoleById(id);
        return ResponseEntity.ok(Response.ok(result, message("role.retrieved.by.id")));
    }

    @GetMapping(ApiPaths.Roles.ROLE_NAME_PATH)
    public ResponseEntity<Response<RoleDTO>> getRoleByName(@PathVariable String name) {
        RoleDTO result = roleService.getRoleByName(name);
        return ResponseEntity.ok(Response.ok(result, message("role.retrieved.by.name")));
    }

    @GetMapping
    public ResponseEntity<Response<List<RoleDTO>>> getAllRoles() {
        List<RoleDTO> result = roleService.getAllRoles();
        return ResponseEntity.ok(Response.ok(result, message("role.retrieved.all")));
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }
}
