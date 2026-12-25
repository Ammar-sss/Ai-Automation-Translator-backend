package com.just.AiAutomationTranslater.translatorservice.authuser.service;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UpdateUserProfileRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface UserService {

    UserDTO getProfile();
    Page<UserDTO> getAllUsers(Pageable pageable);
    UserDTO getUserById(long id);
    UserDTO getUserByEmail(String email);
    UserDTO updateProfile(UpdateUserProfileRequest updateUserProfileRequest);
    void deleteUserByID(long id);
    void deleteUserByEmail(String email);
    void deActivateUserByID(long id);
    void activateUserByID(long id);
    void deActivateUserByEmail(String email);
    void deleteMyAccount(String currentPassword);
    void assignRole(long userId, long roleId);
    void removeRole(long userId, long roleId);
}
