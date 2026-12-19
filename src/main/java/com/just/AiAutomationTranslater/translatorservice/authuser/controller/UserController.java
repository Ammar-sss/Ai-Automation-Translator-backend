package com.just.AiAutomationTranslater.translatorservice.authuser.controller;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UpdateUserProfileRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.UserService;
import com.just.AiAutomationTranslater.translatorservice.res.Response;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;
    private final MessageSource messageSource;

    @GetMapping("/me")
    public ResponseEntity<Response<UserDTO>> getProfile(){
        UserDTO userDTO = userService.getProfile();
        return ResponseEntity.ok(Response.ok(userDTO, message("user.profile.retrieved")));
    }

    @PutMapping("/me")
    public ResponseEntity<Response<UserDTO>> updateProfile(@Valid @RequestBody UpdateUserProfileRequest updateUserProfileRequest){
        UserDTO userDTO = userService.updateProfile(updateUserProfileRequest);
        return ResponseEntity.ok(Response.ok(userDTO, message("user.profile.updated")));
    }

    @DeleteMapping("/me")
    public ResponseEntity<Response<Void>> deleteMyAccount(){
        userService.deleteMyAccount();
        return ResponseEntity.ok(Response.message(200, message("user.account.deleted")));
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }
}
