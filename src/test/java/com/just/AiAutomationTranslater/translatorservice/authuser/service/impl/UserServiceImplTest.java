package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.RefreshTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.security.AuthUser;
import com.just.AiAutomationTranslater.translatorservice.exceptions.ConflictException;
import com.just.AiAutomationTranslater.translatorservice.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.role.repository.RoleRepository;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private ModelMapper modelMapper;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private RoleRepository roleRepository;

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
    void authenticateCurrentUser() {
        Role userRole = Role.builder().id(2L).roleName("USER").build();
        currentUser = User.builder()
                .id(10L)
                .email("current@example.com")
                .roles(Set.of(userRole))
                .build();
        AuthUser principal = AuthUser.builder().user(currentUser).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, "test", principal.getAuthorities()));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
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
        userService.deleteMyAccount();

        verify(refreshTokenRepository).deleteByUserEmail("current@example.com");
        verify(userRepository).deleteUserById(10L);
        verify(roleRepository, never()).findAdminRolesForUpdate();
    }

    @Test
    void deleteMyAccount_rejectsDeletingLastEnabledAdmin() {
        Role adminRole = Role.builder().id(1L).roleName("ADMIN").build();
        currentUser.setEnabled(true);
        currentUser.setRoles(Set.of(adminRole));
        given(roleRepository.findAdminRolesForUpdate()).willReturn(List.of(adminRole));
        given(userRepository.countEnabledUsersWithAnyRole(List.of(1L))).willReturn(1L);

        assertThatThrownBy(() -> userService.deleteMyAccount())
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
        given(roleRepository.findAdminRolesForUpdate()).willReturn(List.of(adminRole));
        given(userRepository.countEnabledUsersWithAnyRole(List.of(1L))).willReturn(1L);

        assertThatThrownBy(() -> userService.deleteUserByID(20L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Cannot delete the last enabled administrator");

        verify(roleRepository).findAdminRolesForUpdate();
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
        given(roleRepository.findAdminRolesForUpdate()).willReturn(List.of(adminRole));
        given(userRepository.countEnabledUsersWithAnyRole(List.of(1L))).willReturn(2L);

        userService.deleteUserByID(20L);

        verify(refreshTokenRepository).deleteByUserEmail("other-admin@example.com");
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
        given(roleRepository.findAdminRolesForUpdate()).willReturn(List.of(adminRole));
        given(userRepository.countEnabledUsersWithAnyRole(List.of(1L))).willReturn(1L);

        assertThatThrownBy(() -> userService.deActivateUserByID(20L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Cannot deactivate the last enabled administrator");

        verify(roleRepository).findAdminRolesForUpdate();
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
        given(roleRepository.findAdminRolesForUpdate()).willReturn(List.of(adminRole));
        given(userRepository.countEnabledUsersWithAnyRole(List.of(1L))).willReturn(2L);
        given(userRepository.disableIfEnabled(20L)).willReturn(1);

        userService.deActivateUserByID(20L);

        verify(userRepository).disableIfEnabled(20L);
        verify(refreshTokenRepository).revokeAllByUserEmail(eq("other-admin@example.com"), any(Instant.class));
    }
}
