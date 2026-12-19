package com.just.AiAutomationTranslater.translatorservice.authuser.controller;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.UserService;
import com.just.AiAutomationTranslater.translatorservice.res.Response;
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
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {

    private final UserService userService;
    private final MessageSource messageSource;

    @GetMapping("/all")
    public ResponseEntity<Response<Page<UserDTO>>> getAllUsers(Pageable pageable){
        Page<UserDTO> users = userService.getAllUsers(pageable);
        return ResponseEntity.ok(Response.ok(users, message("admin.users.retrieved.all")));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Response<UserDTO>> getUserById(@PathVariable Long id){
        UserDTO user = userService.getUserById(id);
        return ResponseEntity.ok(Response.ok(user, message("admin.user.retrieved")));
    }

    @GetMapping
    public ResponseEntity<Response<UserDTO>> getUserByEmail(@RequestParam String email){
        UserDTO user = userService.getUserByEmail(email);
        return ResponseEntity.ok(Response.ok(user, message("admin.user.retrieved")));
    }


    @DeleteMapping("/{id}")
    public ResponseEntity<Response<Void>> deleteUserByID(@PathVariable Long id){
        userService.deleteUserByID(id);
        return ResponseEntity.ok(Response.message(200, message("admin.user.deleted.by.id")));
    }

    @DeleteMapping
    public ResponseEntity<Response<Void>> deleteUserByEmail(@RequestParam String email){
        userService.deleteUserByEmail(email);
        return ResponseEntity.ok(Response.message(200, message("admin.user.deleted.by.email")));
    }

    @PatchMapping("/{id}/deactivate")
    public ResponseEntity<Response<Void>> deActivateUserByID(@PathVariable Long id){
        userService.deActivateUserByID(id);
        return ResponseEntity.ok(Response.message(200, message("admin.user.deactivated.by.id")));
    }

    @PatchMapping("/{id}/activate")
    public ResponseEntity<Response<Void>> activateUserByID(@PathVariable Long id){
        userService.activateUserByID(id);
        return ResponseEntity.ok(Response.message(200, message("admin.user.activated.by.id")));
    }

    @PatchMapping("/deactivate")
    public ResponseEntity<Response<Void>> deActivateUserByEmail(@RequestParam String email){
        userService.deActivateUserByEmail(email);
        return ResponseEntity.ok(Response.message(200, message("admin.user.deactivated.by.email")));
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }
}
