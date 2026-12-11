package com.just.AiAutomationTranslater.translatorservice.role.controller;

import com.just.AiAutomationTranslater.translatorservice.res.Response;
import com.just.AiAutomationTranslater.translatorservice.role.dto.RoleDTO;
import com.just.AiAutomationTranslater.translatorservice.role.service.RoleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/roles")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class RoleController {

    private final RoleService roleService;

    @PostMapping
    public ResponseEntity<Response<RoleDTO>> createRole(@Valid @RequestBody RoleDTO roleDTO) {
        RoleDTO result = roleService.createRole(roleDTO);
        return ResponseEntity.status(201).body(Response.created(result, "Role created successfully"));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Response<RoleDTO>> updateRole(@PathVariable Long id, @Valid @RequestBody RoleDTO roleDTO) {
        RoleDTO result = roleService.updateRole(id, roleDTO);
        return ResponseEntity.ok(Response.ok(result, "Role updated successfully"));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Response<Void>> deleteRole(@PathVariable Long id) {
        roleService.deleteRole(id);
        return ResponseEntity.ok(Response.message(200, "Role deleted successfully by id"));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Response<RoleDTO>> getRoleById(@PathVariable Long id) {
        RoleDTO result = roleService.getRoleById(id);
        return ResponseEntity.ok(Response.ok(result, "Role retrieved successfully by id"));
    }

    @GetMapping("/name/{name}")
    public ResponseEntity<Response<RoleDTO>> getRoleByName(@PathVariable String name) {
        RoleDTO result = roleService.getRoleByName(name);
        return ResponseEntity.ok(Response.ok(result, "Role retrieved successfully by role name"));
    }

    @GetMapping
    public ResponseEntity<Response<List<RoleDTO>>> getAllRoles() {
        List<RoleDTO> result = roleService.getAllRoles();
        return ResponseEntity.ok(Response.ok(result, "Roles retrieved successfully"));
    }
}
