package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UpdateUserProfileRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.RefreshTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.security.AuthUser;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.UserService;
import com.just.AiAutomationTranslater.translatorservice.exceptions.ConflictException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import com.just.AiAutomationTranslater.translatorservice.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.role.repository.RoleRepository;
import lombok.RequiredArgsConstructor;
import org.modelmapper.ModelMapper;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;


@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private static final int MAX_ADMIN_PAGE_SIZE = 100;

    private final UserRepository userRepository;
    private final ModelMapper modelMapper;
    private final RefreshTokenRepository refreshTokenRepository;
    private final RoleRepository roleRepository;
    private final MessageSource messageSource;

    @Override
    public User getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();

        if (auth == null || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof AuthUser authUser)) {
            throw new UnauthorizedAccessException(message("user.authentication.required"));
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
        int pageSize = Math.clamp(pageable.getPageSize(), 1, MAX_ADMIN_PAGE_SIZE);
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
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));

        return modelMapper.map(user, UserDTO.class);
    }

    @Override
    public UserDTO getUserByEmail(String email) {
        User user = userRepository.findByEmail(normalize(email))
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));

        return modelMapper.map(user, UserDTO.class);
    }

    @Override
    @Transactional
    public UserDTO updateProfile(UpdateUserProfileRequest updateUserProfileRequest) {
        Long userId = getCurrentUser().getId();

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));

        user.setUsername(updateUserProfileRequest.getUsername().trim());

        return modelMapper.map(user, UserDTO.class);
    }

    @Override
    @Transactional
    public void deleteUserByID(long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));

        deleteOtherAccount(user);
    }

    @Override
    @Transactional
    public void deleteUserByEmail(String email) {
        User user = userRepository.findByEmail(normalize(email))
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));

        deleteOtherAccount(user);
    }

    @Override
    @Transactional
    public void deActivateUserByID(long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));

        deactivateAccount(user);
    }

    @Override
    @Transactional
    public void activateUserByID(long id) {
        userRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));

        if (userRepository.enableIfDisabled(id) == 0) {
            throw new ConflictException(message("user.already.active"));
        }
    }

    @Override
    @Transactional
    public void deActivateUserByEmail(String email) {
        User user = userRepository.findByEmail(normalize(email))
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));

        deactivateAccount(user);
    }

    @Override
    @Transactional
    public void deleteMyAccount() {
        deleteAccount(getCurrentUser());
    }

    private void deactivateAccount(User user) {
        if (Objects.equals(getCurrentUser().getId(), user.getId())) {
            throw new ConflictException(message("user.admin.cannot.deactivate.self"));
        }

        preventDeactivatingLastEnabledAdmin(user);
        if (userRepository.disableIfEnabled(user.getId()) == 0) {
            throw new ConflictException(message("user.already.deactivated"));
        }
        refreshTokenRepository.revokeAllByUserEmail(user.getEmail(), Instant.now());
    }

    private void deleteOtherAccount(User user) {
        if (Objects.equals(getCurrentUser().getId(), user.getId())) {
            throw new ConflictException(message("user.admin.cannot.delete.self"));
        }

        deleteAccount(user);
    }

    private void deleteAccount(User user) {
        preventDeletingLastEnabledAdmin(user);
        refreshTokenRepository.deleteByUserEmail(user.getEmail());
        userRepository.deleteUserById(user.getId());
    }

    private void preventDeletingLastEnabledAdmin(User user) {
        if (!isEnabledAdmin(user)) {
            return;
        }

        List<Role> adminRoles = roleRepository.findAdminRolesForUpdate();
        if (adminRoles.isEmpty()) {
            throw new IllegalStateException("No administrator role is configured");
        }

        List<Long> adminRoleIds = adminRoles.stream().map(Role::getId).toList();
        if (userRepository.countEnabledUsersWithAnyRole(adminRoleIds) <= 1) {
            throw new ConflictException(message("user.admin.last.delete"));
        }
    }

    private void preventDeactivatingLastEnabledAdmin(User user) {
        if (!isEnabledAdmin(user)) {
            return;
        }

        List<Role> adminRoles = roleRepository.findAdminRolesForUpdate();
        if (adminRoles.isEmpty()) {
            throw new IllegalStateException("No administrator role is configured");
        }

        List<Long> adminRoleIds = adminRoles.stream().map(Role::getId).toList();
        if (userRepository.countEnabledUsersWithAnyRole(adminRoleIds) <= 1) {
            throw new ConflictException(message("user.admin.last.deactivate"));
        }
    }

    private static boolean isEnabledAdmin(User user) {
        return user.isEnabled() && !doesNotHaveAdminRole(user);
    }

    private static boolean doesNotHaveAdminRole(User user) {
        return user.getRoles().stream()
                .map(Role::getRoleName)
                .noneMatch(roleName -> "ADMIN".equalsIgnoreCase(roleName)
                        || "ROLE_ADMIN".equalsIgnoreCase(roleName));
    }

    private static String normalize(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }

}
