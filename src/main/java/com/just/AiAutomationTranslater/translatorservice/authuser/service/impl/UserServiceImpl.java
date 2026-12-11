package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UpdateUserProfile;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.RefreshTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.security.AuthUser;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.UserService;
import com.just.AiAutomationTranslater.translatorservice.exceptions.ConflictException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;


@Service
@RequiredArgsConstructor
@Slf4j
public class UserServiceImpl implements UserService {

    private static final int MAX_ADMIN_PAGE_SIZE = 100;

    private final UserRepository userRepository;
    private final ModelMapper modelMapper;
    private final RefreshTokenRepository refreshTokenRepository;

    @Override
    public User getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();

        if (auth == null || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof AuthUser authUser)) {
            throw new UnauthorizedAccessException("Authentication required");
        }

        return authUser.getUser();
    }

    @Override
    public UserDTO getProfile() {
        User currentUser = getCurrentUser();
        return modelMapper.map(currentUser, UserDTO.class);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<UserDTO> getAllUsers(Pageable pageable) {
        int pageSize = Math.max(1, Math.min(pageable.getPageSize(), MAX_ADMIN_PAGE_SIZE));
        Pageable boundedPage = PageRequest.of(
                pageable.getPageNumber(),
                pageSize,
                Sort.by(Sort.Order.asc("id")));
        return userRepository.findAll(boundedPage)
                .map(user -> modelMapper.map(user, UserDTO.class));
    }

    @Override
    public UserDTO getUserById(long id) {

        User user = userRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("User not found"));

        return modelMapper.map(user, UserDTO.class);
    }

    @Override
    public UserDTO getUserByEmail(String email) {
        User user = userRepository.findByEmail(normalize(email))
                .orElseThrow(() -> new NotFoundException("User not found"));

        return modelMapper.map(user, UserDTO.class);
    }

    @Override
    @Transactional
    public UserDTO updateProfile(UpdateUserProfile updateUserProfile) {
        Long userId = getCurrentUser().getId();

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("User not found"));

        user.setUsername(updateUserProfile.getUsername().trim());

        return modelMapper.map(user, UserDTO.class);
    }

    @Override
    @Transactional
    public void deleteUserByID(long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("User not found"));

        deleteAccount(user);
    }

    @Override
    @Transactional
    public void deleteUserByEmail(String email) {
        User user = userRepository.findByEmail(normalize(email))
                .orElseThrow(() -> new NotFoundException("User not found"));

        deleteAccount(user);
    }

    @Override
    @Transactional
    public void deActivateUserByID(long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("User not found"));

        if (!user.isEnabled()){
            throw new ConflictException("User already deActivate");
        }

        user.setEnabled(false);
    }

    @Override
    public void activateUserByID(long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("User not found"));

        if (user.isEnabled()){
            throw new ConflictException("User already activate");
        }

        user.setEnabled(true);
        userRepository.save(user);
    }

    @Override
    public void deActivateUserByEmail(String email) {
        User user = userRepository.findByEmail(normalize(email))
                .orElseThrow(() -> new NotFoundException("User not found"));

        if (!user.isEnabled()) {
            throw new ConflictException("User already deActivate");
        }

        user.setEnabled(false);
        userRepository.save(user);
    }

    private void deleteAccount(User user) {
        refreshTokenRepository.deleteByUserEmail(user.getEmail());
        userRepository.deleteUserById(user.getId());
    }

    private static String normalize(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

}
