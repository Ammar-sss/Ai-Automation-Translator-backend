package com.just.AiAutomationTranslater.translatorservice.authuser.service;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UpdateUserProfileRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface UserService {

    User getCurrentUser();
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
    void deleteMyAccount();
}
