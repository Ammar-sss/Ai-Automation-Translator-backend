package com.just.AiAutomationTranslater.translatorservice.authuser.controller;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.UserService;
import com.just.AiAutomationTranslater.translatorservice.res.Response;
import lombok.RequiredArgsConstructor;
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

    @GetMapping("/all")
    public ResponseEntity<Response<Page<UserDTO>>> getAllUsers(Pageable pageable){
        Page<UserDTO> users = userService.getAllUsers(pageable);
        return ResponseEntity.ok(Response.ok(users, "All users retrieved successfully"));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Response<UserDTO>> getUserById(@PathVariable Long id){
        UserDTO user = userService.getUserById(id);
        return ResponseEntity.ok(Response.ok(user, "users retrieved successfully by id"));
    }

    @GetMapping
    public ResponseEntity<Response<UserDTO>> getUserByEmail(@RequestParam String email){
        UserDTO user = userService.getUserByEmail(email);
        return ResponseEntity.ok(Response.ok(user, "users retrieved successfully by id"));
    }


    @DeleteMapping("/{id}")
    public ResponseEntity<Response<Void>> deleteUserByID(@PathVariable Long id){
        userService.deleteUserByID(id);
        return ResponseEntity.ok(Response.message(200, "User deleted successfully by id"));
    }

    @DeleteMapping
    public ResponseEntity<Response<Void>> deleteUserByEmail(@RequestParam String email){
        userService.deleteUserByEmail(email);
        return ResponseEntity.ok(Response.message(200, "User deleted successfully by email"));
    }

    @PatchMapping("/{id}/deactivate")
    public ResponseEntity<Response<Void>> deActivateUserByID(@PathVariable Long id){
        userService.deActivateUserByID(id);
        return ResponseEntity.ok(Response.message(200, "User deActivate successfully by id"));
    }

    @PatchMapping("/{id}/activate")
    public ResponseEntity<Response<Void>> activateUserByID(@PathVariable Long id){
        userService.activateUserByID(id);
        return ResponseEntity.ok(Response.message(200, "User activate successfully by id"));
    }

    @PatchMapping("/deactivate")
    public ResponseEntity<Response<Void>> deActivateUserByEmail(@RequestParam String email){
        userService.deActivateUserByEmail(email);
        return ResponseEntity.ok(Response.message(200, "User deActivate successfully by email"));
    }
}
