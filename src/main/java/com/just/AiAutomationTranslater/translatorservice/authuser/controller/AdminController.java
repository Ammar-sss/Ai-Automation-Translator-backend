package com.just.AiAutomationTranslater.translatorservice.authuser.controller;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.UserService;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiPaths;
import com.just.AiAutomationTranslater.translatorservice.common.web.Response;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping(ApiPaths.ADMIN)
@PreAuthorize("hasRole(T(com.just.AiAutomationTranslater.translatorservice.authuser.role.RoleNames).ADMIN)")
public class AdminController {

    private final UserService userService;
    private final MessageSource messageSource;

    @GetMapping(ApiPaths.Admin.ALL_PATH)
    public ResponseEntity<Response<Page<UserDTO>>> getAllUsers(Pageable pageable){
        Page<UserDTO> users = userService.getAllUsers(pageable);
        return ResponseEntity.ok(Response.ok(users, message("admin.users.retrieved.all")));
    }

    @GetMapping(ApiPaths.Admin.USER_ID_PATH)
    public ResponseEntity<Response<UserDTO>> getUserById(@PathVariable Long id){
        UserDTO user = userService.getUserById(id);
        return ResponseEntity.ok(Response.ok(user, message("admin.user.retrieved")));
    }

    @GetMapping
    public ResponseEntity<Response<UserDTO>> getUserByEmail(@RequestParam String email){
        UserDTO user = userService.getUserByEmail(email);
        return ResponseEntity.ok(Response.ok(user, message("admin.user.retrieved")));
    }


    @DeleteMapping(ApiPaths.Admin.USER_ID_PATH)
    public ResponseEntity<Response<Void>> deleteUserByID(@PathVariable Long id){
        userService.deleteUserByID(id);
        return ResponseEntity.ok(Response.message(200, message("admin.user.deleted.by.id")));
    }

    @DeleteMapping
    public ResponseEntity<Response<Void>> deleteUserByEmail(@RequestParam String email){
        userService.deleteUserByEmail(email);
        return ResponseEntity.ok(Response.message(200, message("admin.user.deleted.by.email")));
    }

    @PatchMapping(ApiPaths.Admin.DEACTIVATE_ID_PATH)
    public ResponseEntity<Response<Void>> deActivateUserByID(@PathVariable Long id){
        userService.deActivateUserByID(id);
        return ResponseEntity.ok(Response.message(200, message("admin.user.deactivated.by.id")));
    }

    @PatchMapping(ApiPaths.Admin.ACTIVATE_ID_PATH)
    public ResponseEntity<Response<Void>> activateUserByID(@PathVariable Long id){
        userService.activateUserByID(id);
        return ResponseEntity.ok(Response.message(200, message("admin.user.activated.by.id")));
    }

    @PatchMapping(ApiPaths.Admin.DEACTIVATE_PATH)
    public ResponseEntity<Response<Void>> deActivateUserByEmail(@RequestParam String email){
        userService.deActivateUserByEmail(email);
        return ResponseEntity.ok(Response.message(200, message("admin.user.deactivated.by.email")));
    }

    @PutMapping(ApiPaths.Admin.USER_ROLE_PATH)
    public ResponseEntity<Response<Void>> assignRole(@PathVariable Long id, @PathVariable Long roleId) {
        userService.assignRole(id, roleId);
        return ResponseEntity.ok(Response.message(200, message("admin.user.role.assigned")));
    }

    @DeleteMapping(ApiPaths.Admin.USER_ROLE_PATH)
    public ResponseEntity<Response<Void>> removeRole(@PathVariable Long id, @PathVariable Long roleId) {
        userService.removeRole(id, roleId);
        return ResponseEntity.ok(Response.message(200, message("admin.user.role.removed")));
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }
}
