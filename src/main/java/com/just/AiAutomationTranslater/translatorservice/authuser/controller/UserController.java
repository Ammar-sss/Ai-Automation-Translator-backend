package com.just.AiAutomationTranslater.translatorservice.authuser.controller;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.ChangePasswordRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.DeleteMyAccountRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UpdateUserProfileRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.PasswordManagementService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.UserService;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiPaths;
import com.just.AiAutomationTranslater.translatorservice.common.web.Response;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping(ApiPaths.Users.BASE)
public class UserController {

    private final UserService userService;
    private final PasswordManagementService passwordManagementService;
    private final MessageSource messageSource;

    @GetMapping(ApiPaths.Users.ME_PATH)
    public ResponseEntity<Response<UserDTO>> getProfile(){
        UserDTO userDTO = userService.getProfile();
        return ResponseEntity.ok(Response.ok(userDTO, message("user.profile.retrieved")));
    }

    @PutMapping(ApiPaths.Users.ME_PATH)
    public ResponseEntity<Response<UserDTO>> updateProfile(@Valid @RequestBody UpdateUserProfileRequest updateUserProfileRequest){
        UserDTO userDTO = userService.updateProfile(updateUserProfileRequest);
        return ResponseEntity.ok(Response.ok(userDTO, message("user.profile.updated")));
    }

    @DeleteMapping(ApiPaths.Users.ME_PATH)
    public ResponseEntity<Response<Void>> deleteMyAccount(
            @Valid @RequestBody DeleteMyAccountRequest request) {
        userService.deleteMyAccount(request.getPassword());
        return ResponseEntity.ok(Response.message(200, message("user.account.deleted")));
    }

    @PostMapping(ApiPaths.Users.ME_PASSWORD_PATH)
    public ResponseEntity<Response<Void>> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        passwordManagementService.changePassword(request.getCurrentPassword(), request.getNewPassword());
        return ResponseEntity.ok(Response.message(200, message("auth.password.changed")));
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }
}
