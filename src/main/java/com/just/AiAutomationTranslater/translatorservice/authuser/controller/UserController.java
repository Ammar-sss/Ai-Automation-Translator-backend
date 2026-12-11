package com.just.AiAutomationTranslater.translatorservice.authuser.controller;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UpdateUserProfile;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.UserService;
import com.just.AiAutomationTranslater.translatorservice.res.Response;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;

    @GetMapping("/me")
    public ResponseEntity<Response<UserDTO>> getProfile(){
        UserDTO userDTO = userService.getProfile();
        return ResponseEntity.ok(Response.ok(userDTO, "users retrieved successfully by id"));
    }

    @PutMapping("/me")
    public ResponseEntity<Response<UserDTO>> updateProfile(@Valid @RequestBody UpdateUserProfile updateUserProfile){
        UserDTO userDTO = userService.updateProfile(updateUserProfile);
        return ResponseEntity.ok(Response.ok(userDTO, "User updated successfully"));
    }
}
