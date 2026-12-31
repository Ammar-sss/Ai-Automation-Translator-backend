package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UpdateUserProfileRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.RefreshTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserIdentityRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.RoleNames;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.repository.RoleRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.UserService;
import com.just.AiAutomationTranslater.translatorservice.common.EmailNormalizer;
import com.just.AiAutomationTranslater.translatorservice.exceptions.ConflictException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import com.just.AiAutomationTranslater.translatorservice.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.modelmapper.ModelMapper;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

import static com.just.AiAutomationTranslater.translatorservice.authuser.service.impl.RefreshTokenServiceImpl.getUserDTO;


@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private static final int MAX_ADMIN_PAGE_SIZE = 100;

    private final UserRepository userRepository;
    private final UserIdentityRepository userIdentityRepository;
    private final ModelMapper modelMapper;
    private final RefreshTokenRepository refreshTokenRepository;
    private final RoleRepository roleRepository;
    private final MessageSource messageSource;
    private final PasswordEncoder passwordEncoder;
    private final CurrentUser currentUser;

    @Override
    public UserDTO getProfile() {
        User user = userRepository.findById(currentUser.getId())
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));
        return toUserDTO(user);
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
                .map(this::toUserDTO);
    }

    @Override
    public UserDTO getUserById(long id) {

        User user = userRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));

        return toUserDTO(user);
    }

    @Override
    public UserDTO getUserByEmail(String email) {
        User user = userRepository.findByEmail(EmailNormalizer.normalize(email))
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));

        return toUserDTO(user);
    }

    @Override
    @Transactional
    public UserDTO updateProfile(UpdateUserProfileRequest updateUserProfileRequest) {
        Long userId = currentUser.getId();

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));

        user.setUsername(updateUserProfileRequest.getUsername().trim());

        return toUserDTO(user);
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
        User user = userRepository.findByEmail(EmailNormalizer.normalize(email))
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
        User user = userRepository.findByEmail(EmailNormalizer.normalize(email))
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));

        deactivateAccount(user);
    }

    @Override
    @Transactional
    public void deleteMyAccount(String currentPassword) {
        User user = userRepository.findById(currentUser.getId())
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));

        if (user.getPassword() != null
                && (currentPassword == null || !passwordEncoder.matches(currentPassword, user.getPassword()))) {
            throw new UnauthorizedAccessException(message("auth.invalid.credentials"));
        }

        deleteAccount(user);
    }

    @Override
    @Transactional
    public void assignRole(long userId, long roleId) {
        Role role = roleRepository.findById(roleId)
                .orElseThrow(() -> new NotFoundException(message("role.not.found")));
        lockAdminRoleIfNecessary(role);

        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));
        if (hasRole(user, role)) {
            return;
        }

        user.getRoles().add(role);
        refreshTokenRepository.revokeAllByUserEmail(user.getEmail(), Instant.now());
    }

    @Override
    @Transactional
    public void removeRole(long userId, long roleId) {
        Role role = roleRepository.findById(roleId)
                .orElseThrow(() -> new NotFoundException(message("role.not.found")));
        List<Role> adminRoles = isAdminRole(role) ? lockAdminRoles() : List.of();

        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));
        if (!hasRole(user, role)) {
            return;
        }

        if (user.isEnabled() && isAdminRole(role)) {
            List<Long> adminRoleIds = adminRoles.stream().map(Role::getId).toList();
            if (userRepository.countEnabledUsersWithAnyRole(adminRoleIds) <= 1) {
                throw new ConflictException(message("user.admin.last.role.remove"));
            }
        }

        user.getRoles().removeIf(assignedRole -> Objects.equals(assignedRole.getId(), role.getId()));
        refreshTokenRepository.revokeAllByUserEmail(user.getEmail(), Instant.now());
    }

    private void deactivateAccount(User user) {
        if (Objects.equals(currentUser.getId(), user.getId())) {
            throw new ConflictException(message("user.admin.cannot.deactivate.self"));
        }

        preventDeactivatingLastEnabledAdmin(user);
        if (userRepository.disableIfEnabled(user.getId()) == 0) {
            throw new ConflictException(message("user.already.deactivated"));
        }
        refreshTokenRepository.revokeAllByUserEmail(user.getEmail(), Instant.now());
    }

    private void deleteOtherAccount(User user) {
        if (Objects.equals(currentUser.getId(), user.getId())) {
            throw new ConflictException(message("user.admin.cannot.delete.self"));
        }

        deleteAccount(user);
    }

    private void deleteAccount(User user) {
        preventDeletingLastEnabledAdmin(user);
        refreshTokenRepository.deleteByUserEmail(user.getEmail());
        userRepository.deleteUserById(user.getId());
    }

    private UserDTO toUserDTO(User user) {
        return getUserDTO(user, modelMapper, userIdentityRepository);
    }

    private void preventDeletingLastEnabledAdmin(User user) {
        if (!isEnabledAdmin(user)) {
            return;
        }

        List<Role> adminRoles = lockAdminRoles();
        List<Long> adminRoleIds = adminRoles.stream().map(Role::getId).toList();
        if (userRepository.countEnabledUsersWithAnyRole(adminRoleIds) <= 1) {
            throw new ConflictException(message("user.admin.last.delete"));
        }
    }

    private void preventDeactivatingLastEnabledAdmin(User user) {
        if (!isEnabledAdmin(user)) {
            return;
        }

        List<Role> adminRoles = lockAdminRoles();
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
                .noneMatch(UserServiceImpl::isAdminRole);
    }

    private List<Role> lockAdminRoles() {
        List<Role> adminRoles = roleRepository.findRolesByNamesForUpdate(List.of(RoleNames.ADMIN));
        if (adminRoles.isEmpty()) {
            throw new IllegalStateException("No administrator role is configured");
        }
        return adminRoles;
    }

    private void lockAdminRoleIfNecessary(Role role) {
        if (isAdminRole(role)) {
            lockAdminRoles();
        }
    }

    private static boolean isAdminRole(Role role) {
        return RoleNames.ADMIN.equals(RoleNames.canonicalize(role.getRoleName()));
    }

    private static boolean hasRole(User user, Role role) {
        return user.getRoles().stream()
                .anyMatch(assignedRole -> Objects.equals(assignedRole.getId(), role.getId()));
    }


    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }

}
