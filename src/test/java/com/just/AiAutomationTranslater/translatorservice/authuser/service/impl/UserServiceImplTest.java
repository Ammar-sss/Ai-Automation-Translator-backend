package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.UserIdentity;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.RefreshTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserIdentityRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.RoleNames;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.repository.RoleRepository;
import com.just.AiAutomationTranslater.translatorservice.exceptions.ConflictException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import com.just.AiAutomationTranslater.translatorservice.security.CurrentUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.modelmapper.ModelMapper;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

    private static final String CURRENT_PASSWORD = "CurrentPassword123!";

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserIdentityRepository userIdentityRepository;

    @Mock
    private ModelMapper modelMapper;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private CurrentUser currentUserComponent;

    @Spy
    private ResourceBundleMessageSource messageSource = messageSource();

    @InjectMocks
    private UserServiceImpl userService;

    private User currentUser;

    private static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        return messageSource;
    }

    @BeforeEach
    void setCurrentUser() {
        Role userRole = Role.builder().id(2L).roleName("USER").build();
        currentUser = User.builder()
                .id(10L)
                .email("current@example.com")
                .password("stored-password-hash")
                .roles(Set.of(userRole))
                .build();
        lenient().when(currentUserComponent.getId()).thenReturn(10L);
    }

    @Test
    void getAllUsers_capsPageSizeAndUsesStableSort() {
        User user = User.builder().id(12L).username("testuser").build();
        UserDTO dto = new UserDTO();
        given(userRepository.findAll(any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(user)));
        given(modelMapper.map(user, UserDTO.class)).willReturn(dto);

        Page<UserDTO> result = userService.getAllUsers(PageRequest.of(0, 500));

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(userRepository).findAll(pageableCaptor.capture());
        assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(100);
        assertThat(pageableCaptor.getValue().getSort()).isEqualTo(Sort.by(Sort.Order.asc("id")));
        assertThat(result.getContent()).containsExactly(dto);
        verify(userRepository, never()).findAll();
    }

    @Test
    void getProfile_includesVerifiedEmailAndPersistedGoogleLinkStatus() {
        currentUser.setEmailVerified(true);
        UserDTO dto = new UserDTO();
        UserIdentity googleIdentity = UserIdentity.builder()
                .user(currentUser)
                .issuer("https://accounts.google.com")
                .subject("google-subject")
                .build();
        given(userRepository.findById(10L)).willReturn(Optional.of(currentUser));
        given(modelMapper.map(currentUser, UserDTO.class)).willReturn(dto);
        given(userIdentityRepository.findAllByUser_Id(10L)).willReturn(List.of(googleIdentity));

        UserDTO result = userService.getProfile();

        assertThat(result.isEmailVerified()).isTrue();
        assertThat(result.isGoogleLinked()).isTrue();
        assertThat(result.getLinkedProviders()).containsExactly("google");
    }

    @Test
    void deleteUserById_rejectsDeletingCurrentUser() {
        given(userRepository.findById(10L)).willReturn(Optional.of(currentUser));

        assertThatThrownBy(() -> userService.deleteUserByID(10L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Administrators cannot delete their own account");

        verify(refreshTokenRepository, never()).deleteByUserEmail(any());
        verify(userRepository, never()).deleteUserById(10L);
    }

    @Test
    void deleteMyAccountDeletesCurrentUserAndRefreshTokens() {
        given(userRepository.findById(10L)).willReturn(Optional.of(currentUser));
        given(passwordEncoder.matches(CURRENT_PASSWORD, "stored-password-hash")).willReturn(true);

        userService.deleteMyAccount(CURRENT_PASSWORD);

        verify(passwordEncoder).matches(CURRENT_PASSWORD, "stored-password-hash");
        verify(refreshTokenRepository).deleteByUserEmail("current@example.com");
        verify(userRepository).deleteUserById(10L);
        verify(roleRepository, never()).findRolesByNamesForUpdate(any());
    }

    @Test
    void deleteMyAccount_withIncorrectPasswordPreservesAccountAndRefreshTokens() {
        given(userRepository.findById(10L)).willReturn(Optional.of(currentUser));
        given(passwordEncoder.matches(CURRENT_PASSWORD, "stored-password-hash")).willReturn(false);

        assertThatThrownBy(() -> userService.deleteMyAccount(CURRENT_PASSWORD))
                .isInstanceOf(UnauthorizedAccessException.class)
                .hasMessage("Invalid email or password");

        verify(refreshTokenRepository, never()).deleteByUserEmail(any());
        verify(userRepository, never()).deleteUserById(10L);
    }

    @Test
    void deleteMyAccount_socialOnlyUserCanDeleteThroughAuthenticatedSession() {
        User socialOnlyUser = User.builder()
                .id(10L)
                .username("social-user")
                .email("social@example.com")
                .password(null)
                .enabled(true)
                .emailVerified(true)
                .roles(Set.of())
                .build();
        given(userRepository.findById(10L)).willReturn(Optional.of(socialOnlyUser));

        userService.deleteMyAccount(null);

        verify(passwordEncoder, never()).matches(anyString(), anyString());
        verify(refreshTokenRepository).deleteByUserEmail("social@example.com");
        verify(userRepository).deleteUserById(10L);
    }

    @Test
    void deleteMyAccount_rejectsDeletingLastEnabledAdmin() {
        Role adminRole = Role.builder().id(1L).roleName("ADMIN").build();
        currentUser.setEnabled(true);
        currentUser.setRoles(Set.of(adminRole));
        given(userRepository.findById(10L)).willReturn(Optional.of(currentUser));
        given(passwordEncoder.matches(CURRENT_PASSWORD, "stored-password-hash")).willReturn(true);
        given(roleRepository.findRolesByNamesForUpdate(List.of(RoleNames.ADMIN))).willReturn(List.of(adminRole));
        given(userRepository.countEnabledUsersWithAnyRole(List.of(1L))).willReturn(1L);

        assertThatThrownBy(() -> userService.deleteMyAccount(CURRENT_PASSWORD))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Cannot delete the last enabled administrator");

        verify(refreshTokenRepository, never()).deleteByUserEmail(any());
        verify(userRepository, never()).deleteUserById(10L);
    }

    @Test
    void deleteUserById_rejectsDeletingLastEnabledAdmin() {
        Role adminRole = Role.builder().id(1L).roleName("ADMIN").build();
        User lastAdmin = User.builder()
                .id(20L)
                .email("last-admin@example.com")
                .enabled(true)
                .roles(Set.of(adminRole))
                .build();
        given(userRepository.findById(20L)).willReturn(Optional.of(lastAdmin));
        given(roleRepository.findRolesByNamesForUpdate(List.of(RoleNames.ADMIN))).willReturn(List.of(adminRole));
        given(userRepository.countEnabledUsersWithAnyRole(List.of(1L))).willReturn(1L);

        assertThatThrownBy(() -> userService.deleteUserByID(20L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Cannot delete the last enabled administrator");

        verify(roleRepository).findRolesByNamesForUpdate(List.of(RoleNames.ADMIN));
        verify(refreshTokenRepository, never()).deleteByUserEmail(any());
        verify(userRepository, never()).deleteUserById(20L);
    }

    @Test
    void deleteUserById_allowsDeletingAnAdminWhenAnotherEnabledAdminRemains() {
        Role adminRole = Role.builder().id(1L).roleName("ADMIN").build();
        User otherAdmin = User.builder()
                .id(20L)
                .email("other-admin@example.com")
                .enabled(true)
                .roles(Set.of(adminRole))
                .build();
        given(userRepository.findById(20L)).willReturn(Optional.of(otherAdmin));
        given(roleRepository.findRolesByNamesForUpdate(List.of(RoleNames.ADMIN))).willReturn(List.of(adminRole));
        given(userRepository.countEnabledUsersWithAnyRole(List.of(1L))).willReturn(2L);

        userService.deleteUserByID(20L);

        verify(refreshTokenRepository).deleteByUserEmail("other-admin@example.com");
        verify(userRepository).deleteUserById(20L);
    }

    @Test
    void deleteUserById_doesNotCheckLastAdminForDisabledAdministrator() {
        Role adminRole = Role.builder().id(1L).roleName("ADMIN").build();
        User disabledAdmin = User.builder()
                .id(20L)
                .email("disabled-admin@example.com")
                .enabled(false)
                .roles(Set.of(adminRole))
                .build();
        given(userRepository.findById(20L)).willReturn(Optional.of(disabledAdmin));

        userService.deleteUserByID(20L);

        verify(roleRepository, never()).findRolesByNamesForUpdate(any());
        verify(refreshTokenRepository).deleteByUserEmail("disabled-admin@example.com");
        verify(userRepository).deleteUserById(20L);
    }

    @Test
    void activateUserByIdUsesConditionalUpdateInsteadOfSavingDetachedUser() {
        User disabledUser = User.builder().id(20L).enabled(false).build();
        given(userRepository.findById(20L)).willReturn(Optional.of(disabledUser));
        given(userRepository.enableIfDisabled(20L)).willReturn(1);

        userService.activateUserByID(20L);

        verify(userRepository).enableIfDisabled(20L);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void deactivateUserByIdAtomicallyDisablesAndRevokesRefreshTokens() {
        User enabledUser = User.builder().id(20L).email("target@example.com").enabled(true).build();
        given(userRepository.findById(20L)).willReturn(Optional.of(enabledUser));
        given(userRepository.disableIfEnabled(20L)).willReturn(1);

        userService.deActivateUserByID(20L);

        verify(userRepository).disableIfEnabled(20L);
        verify(refreshTokenRepository).revokeAllByUserEmail(eq("target@example.com"), any(Instant.class));
        verify(userRepository, never()).save(any(User.class));
        verify(roleRepository, never()).findRolesByNamesForUpdate(any());
    }

    @Test
    void deactivateUserById_doesNotCheckLastAdminForDisabledAdministrator() {
        Role adminRole = Role.builder().id(1L).roleName("ADMIN").build();
        User disabledAdmin = User.builder()
                .id(20L)
                .email("disabled-admin@example.com")
                .enabled(false)
                .roles(Set.of(adminRole))
                .build();
        given(userRepository.findById(20L)).willReturn(Optional.of(disabledAdmin));
        given(userRepository.disableIfEnabled(20L)).willReturn(1);

        userService.deActivateUserByID(20L);

        verify(roleRepository, never()).findRolesByNamesForUpdate(any());
        verify(userRepository).disableIfEnabled(20L);
        verify(refreshTokenRepository).revokeAllByUserEmail(eq("disabled-admin@example.com"), any(Instant.class));
    }

    @Test
    void deactivateUserByEmailAtomicallyDisablesAndRevokesRefreshTokens() {
        User enabledUser = User.builder().id(20L).email("target@example.com").enabled(true).build();
        given(userRepository.findByEmail("target@example.com")).willReturn(Optional.of(enabledUser));
        given(userRepository.disableIfEnabled(20L)).willReturn(1);

        userService.deActivateUserByEmail("target@example.com");

        verify(userRepository).disableIfEnabled(20L);
        verify(refreshTokenRepository).revokeAllByUserEmail(eq("target@example.com"), any(Instant.class));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void deactivateUserByIdRejectsDeactivatingCurrentAdministrator() {
        currentUser.setRoles(new java.util.HashSet<>(currentUser.getRoles()));
        currentUser.getRoles().add(Role.builder().id(1L).roleName("ADMIN").build());
        given(userRepository.findById(10L)).willReturn(Optional.of(currentUser));

        assertThatThrownBy(() -> userService.deActivateUserByID(10L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Administrators cannot deactivate their own account");

        verify(userRepository, never()).disableIfEnabled(10L);
    }

    @Test
    void deactivateUserByIdRejectsDeactivatingLastEnabledAdministrator() {
        Role adminRole = Role.builder().id(1L).roleName("ADMIN").build();
        User lastAdmin = User.builder()
                .id(20L)
                .email("last-admin@example.com")
                .enabled(true)
                .roles(Set.of(adminRole))
                .build();
        given(userRepository.findById(20L)).willReturn(Optional.of(lastAdmin));
        given(roleRepository.findRolesByNamesForUpdate(List.of(RoleNames.ADMIN))).willReturn(List.of(adminRole));
        given(userRepository.countEnabledUsersWithAnyRole(List.of(1L))).willReturn(1L);

        assertThatThrownBy(() -> userService.deActivateUserByID(20L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Cannot deactivate the last enabled administrator");

        verify(roleRepository).findRolesByNamesForUpdate(List.of(RoleNames.ADMIN));
        verify(userRepository, never()).disableIfEnabled(20L);
    }

    @Test
    void deactivateUserByIdAllowsDeactivatingAdminWhenAnotherEnabledAdminRemains() {
        Role adminRole = Role.builder().id(1L).roleName("ADMIN").build();
        User otherAdmin = User.builder()
                .id(20L)
                .email("other-admin@example.com")
                .enabled(true)
                .roles(Set.of(adminRole))
                .build();
        given(userRepository.findById(20L)).willReturn(Optional.of(otherAdmin));
        given(roleRepository.findRolesByNamesForUpdate(List.of(RoleNames.ADMIN))).willReturn(List.of(adminRole));
        given(userRepository.countEnabledUsersWithAnyRole(List.of(1L))).willReturn(2L);
        given(userRepository.disableIfEnabled(20L)).willReturn(1);

        userService.deActivateUserByID(20L);

        verify(userRepository).disableIfEnabled(20L);
        verify(refreshTokenRepository).revokeAllByUserEmail(eq("other-admin@example.com"), any(Instant.class));
    }

    @Test
    void assignRoleAddsRoleAndRevokesRefreshTokens() {
        Role editorRole = Role.builder().id(3L).roleName("EDITOR").build();
        User targetUser = User.builder()
                .id(20L)
                .email("target@example.com")
                .roles(new java.util.HashSet<>())
                .build();
        given(roleRepository.findById(3L)).willReturn(Optional.of(editorRole));
        given(userRepository.findByIdForUpdate(20L)).willReturn(Optional.of(targetUser));

        userService.assignRole(20L, 3L);

        assertThat(targetUser.getRoles()).containsExactly(editorRole);
        verify(refreshTokenRepository).revokeAllByUserEmail(eq("target@example.com"), any(Instant.class));
    }

    @Test
    void removeRoleRejectsRemovingTheLastEnabledAdministratorRole() {
        Role adminRole = Role.builder().id(1L).roleName(RoleNames.ADMIN).build();
        User lastAdmin = User.builder()
                .id(20L)
                .email("last-admin@example.com")
                .enabled(true)
                .roles(new java.util.HashSet<>(Set.of(adminRole)))
                .build();
        given(roleRepository.findById(1L)).willReturn(Optional.of(adminRole));
        given(roleRepository.findRolesByNamesForUpdate(List.of(RoleNames.ADMIN))).willReturn(List.of(adminRole));
        given(userRepository.findByIdForUpdate(20L)).willReturn(Optional.of(lastAdmin));
        given(userRepository.countEnabledUsersWithAnyRole(List.of(1L))).willReturn(1L);

        assertThatThrownBy(() -> userService.removeRole(20L, 1L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Cannot remove the role from the last enabled administrator");

        assertThat(lastAdmin.getRoles()).containsExactly(adminRole);
        verify(refreshTokenRepository, never()).revokeAllByUserEmail(any(String.class), any(Instant.class));
    }

    @Test
    void removeRoleRemovesAdministratorRoleWhenAnotherEnabledAdministratorRemains() {
        Role adminRole = Role.builder().id(1L).roleName(RoleNames.ADMIN).build();
        User targetAdmin = User.builder()
                .id(20L)
                .email("target-admin@example.com")
                .enabled(true)
                .roles(new java.util.HashSet<>(Set.of(adminRole)))
                .build();
        given(roleRepository.findById(1L)).willReturn(Optional.of(adminRole));
        given(roleRepository.findRolesByNamesForUpdate(List.of(RoleNames.ADMIN))).willReturn(List.of(adminRole));
        given(userRepository.findByIdForUpdate(20L)).willReturn(Optional.of(targetAdmin));
        given(userRepository.countEnabledUsersWithAnyRole(List.of(1L))).willReturn(2L);

        userService.removeRole(20L, 1L);

        assertThat(targetAdmin.getRoles()).isEmpty();
        verify(refreshTokenRepository).revokeAllByUserEmail(eq("target-admin@example.com"), any(Instant.class));
    }
}
