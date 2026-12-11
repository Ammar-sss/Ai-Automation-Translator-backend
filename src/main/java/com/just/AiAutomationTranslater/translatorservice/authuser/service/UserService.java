package com.just.AiAutomationTranslater.translatorservice.authuser.service;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UpdateUserProfile;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;

import java.util.List;

public interface UserService {

    User getCurrentUser();
    UserDTO getProfile();
    List<UserDTO> getAllUsers();
    UserDTO getUserById(long id);
    UserDTO getUserByEmail(String email);
    UserDTO updateProfile(UpdateUserProfile updateUserProfile);
    void deleteUserByID(long id);
    void deleteUserByEmail(String email);
    void deActivateUserByID(long id);
    void activateUserByID(long id);
    void deActivateUserByEmail(String email);
}
