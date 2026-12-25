package com.just.AiAutomationTranslater.translatorservice.authuser.role.service.impl;

import com.just.AiAutomationTranslater.translatorservice.exceptions.ConflictException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.dto.RoleDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.repository.RoleRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.modelmapper.ModelMapper;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class RoleServiceImplTest {

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private ModelMapper modelMapper;

    @Spy
    private ResourceBundleMessageSource messageSource = messageSource();

    @InjectMocks
    private RoleServiceImpl roleService;

    private static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        return messageSource;
    }

    @Test
    void createRole_savesMappedRoleWithoutClientSuppliedId() {
        RoleDTO request = roleDTO("EDITOR");
        request.setId(99L);
        Role mappedRole = Role.builder().id(99L).roleName("EDITOR").build();
        Role savedRole = Role.builder().id(1L).roleName("EDITOR").build();
        RoleDTO expected = roleDTO("EDITOR");
        given(roleRepository.existsByRoleName("EDITOR")).willReturn(false);
        given(modelMapper.map(request, Role.class)).willReturn(mappedRole);
        given(roleRepository.save(mappedRole)).willReturn(savedRole);
        given(modelMapper.map(savedRole, RoleDTO.class)).willReturn(expected);

        RoleDTO result = roleService.createRole(request);

        ArgumentCaptor<Role> roleCaptor = ArgumentCaptor.forClass(Role.class);
        verify(roleRepository).save(roleCaptor.capture());
        assertThat(roleCaptor.getValue().getId()).isNull();
        assertThat(result).isSameAs(expected);
    }

    @Test
    void createRole_trimsNameBeforeCheckingAndSaving() {
        RoleDTO request = roleDTO("  EDITOR  ");
        Role mappedRole = Role.builder().roleName("  EDITOR  ").build();
        Role savedRole = Role.builder().id(1L).roleName("EDITOR").build();
        given(roleRepository.existsByRoleName("EDITOR")).willReturn(false);
        given(modelMapper.map(request, Role.class)).willReturn(mappedRole);
        given(roleRepository.save(mappedRole)).willReturn(savedRole);
        given(modelMapper.map(savedRole, RoleDTO.class)).willReturn(roleDTO("EDITOR"));

        roleService.createRole(request);

        assertThat(mappedRole.getRoleName()).isEqualTo("EDITOR");
        verify(roleRepository).existsByRoleName("EDITOR");
        verify(roleRepository).save(mappedRole);
    }

    @Test
    void createRole_canonicalizesRolePrefixAndCaseBeforeCheckingAndSaving() {
        RoleDTO request = roleDTO(" role_editor ");
        Role mappedRole = Role.builder().roleName(" role_editor ").build();
        Role savedRole = Role.builder().id(1L).roleName("EDITOR").build();
        given(roleRepository.existsByRoleName("EDITOR")).willReturn(false);
        given(modelMapper.map(request, Role.class)).willReturn(mappedRole);
        given(roleRepository.save(mappedRole)).willReturn(savedRole);
        given(modelMapper.map(savedRole, RoleDTO.class)).willReturn(roleDTO("EDITOR"));

        roleService.createRole(request);

        assertThat(mappedRole.getRoleName()).isEqualTo("EDITOR");
        verify(roleRepository).existsByRoleName("EDITOR");
        verify(roleRepository).save(mappedRole);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "user", "ROLE_ADMIN", "role_user", "  ADMIN  ", " ROLE_ADMIN "})
    void createRole_rejectsReservedSystemRoleNames(String roleName) {
        assertThatThrownBy(() -> roleService.createRole(roleDTO(roleName)))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Role already exists");

        verify(roleRepository, never()).existsByRoleName(any());
        verify(roleRepository, never()).save(any(Role.class));
    }

    @Test
    void createRole_rejectsAnExistingRoleName() {
        RoleDTO request = roleDTO("EDITOR");
        given(roleRepository.existsByRoleName("EDITOR")).willReturn(true);

        assertThatThrownBy(() -> roleService.createRole(request))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Role already exists");

        verify(roleRepository, never()).save(any(Role.class));
        verify(modelMapper, never()).map(request, Role.class);
    }

    @Test
    void updateRole_trimsAndSavesRoleName() {
        Role existingRole = Role.builder().id(7L).roleName("EDITOR").build();
        RoleDTO request = roleDTO("  EDITOR  ");
        RoleDTO expected = roleDTO("EDITOR");
        given(roleRepository.findById(7L)).willReturn(Optional.of(existingRole));
        given(roleRepository.findByRoleName("EDITOR")).willReturn(Optional.empty());
        given(roleRepository.save(existingRole)).willReturn(existingRole);
        given(modelMapper.map(existingRole, RoleDTO.class)).willReturn(expected);

        RoleDTO result = roleService.updateRole(7L, request);

        assertThat(existingRole.getRoleName()).isEqualTo("EDITOR");
        assertThat(result).isSameAs(expected);
        verify(roleRepository).save(existingRole);
    }

    @Test
    void updateRole_allowsKeepingTheCurrentRoleName() {
        Role existingRole = Role.builder().id(7L).roleName("EDITOR").build();
        RoleDTO request = roleDTO("EDITOR");
        given(roleRepository.findById(7L)).willReturn(Optional.of(existingRole));
        given(roleRepository.findByRoleName("EDITOR")).willReturn(Optional.of(existingRole));
        given(roleRepository.save(existingRole)).willReturn(existingRole);
        given(modelMapper.map(existingRole, RoleDTO.class)).willReturn(request);

        RoleDTO result = roleService.updateRole(7L, request);

        assertThat(result).isSameAs(request);
        verify(roleRepository).save(existingRole);
    }

    @Test
    void updateRole_rejectsRenamingSystemRole() {
        Role adminRole = Role.builder().id(1L).roleName("ADMIN").build();
        given(roleRepository.findById(1L)).willReturn(Optional.of(adminRole));

        assertThatThrownBy(() -> roleService.updateRole(1L, roleDTO("EDITOR")))
                .isInstanceOf(ConflictException.class)
                .hasMessage("System roles cannot be renamed");

        verify(roleRepository, never()).save(any(Role.class));
    }

    @Test
    void updateRole_rejectsUsingReservedNameForCustomRole() {
        Role customRole = Role.builder().id(7L).roleName("EDITOR").build();
        given(roleRepository.findById(7L)).willReturn(Optional.of(customRole));

        assertThatThrownBy(() -> roleService.updateRole(7L, roleDTO("USER")))
                .isInstanceOf(ConflictException.class)
                .hasMessage("System role names are reserved");

        verify(roleRepository, never()).save(any(Role.class));
    }

    @Test
    void updateRole_rejectsReservedNameSurroundedByWhitespace() {
        Role customRole = Role.builder().id(7L).roleName("EDITOR").build();
        given(roleRepository.findById(7L)).willReturn(Optional.of(customRole));

        assertThatThrownBy(() -> roleService.updateRole(7L, roleDTO(" ROLE_ADMIN ")))
                .isInstanceOf(ConflictException.class)
                .hasMessage("System role names are reserved");

        verify(roleRepository, never()).findByRoleName(any());
        verify(roleRepository, never()).save(any(Role.class));
    }

    @Test
    void updateRole_rejectsNameOwnedByAnotherRole() {
        Role existingRole = Role.builder().id(7L).roleName("EDITOR").build();
        Role duplicateRole = Role.builder().id(8L).roleName("REVIEWER").build();
        given(roleRepository.findById(7L)).willReturn(Optional.of(existingRole));
        given(roleRepository.findByRoleName("REVIEWER")).willReturn(Optional.of(duplicateRole));

        assertThatThrownBy(() -> roleService.updateRole(7L, roleDTO("REVIEWER")))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Role name already exists");

        verify(roleRepository, never()).save(any(Role.class));
    }

    @Test
    void updateRole_throwsNotFoundWhenRoleDoesNotExist() {
        given(roleRepository.findById(404L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> roleService.updateRole(404L, roleDTO("EDITOR")))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Role not found");

        verify(roleRepository, never()).save(any(Role.class));
    }

    @Test
    void deleteRole_rejectsDeletingSystemRole() {
        Role userRole = Role.builder().id(1L).roleName("USER").build();
        given(roleRepository.findById(1L)).willReturn(Optional.of(userRole));

        assertThatThrownBy(() -> roleService.deleteRole(1L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("System roles cannot be deleted");

        verify(roleRepository, never()).delete(userRole);
    }

    @Test
    void deleteRole_deletesCustomRole() {
        Role customRole = Role.builder().id(2L).roleName("EDITOR").build();
        given(roleRepository.findById(2L)).willReturn(Optional.of(customRole));

        roleService.deleteRole(2L);

        verify(roleRepository).delete(customRole);
    }

    @Test
    void deleteRole_rejectsDeletingCustomRoleAssignedToUsers() {
        Role customRole = Role.builder().id(2L).roleName("EDITOR").build();
        given(roleRepository.findById(2L)).willReturn(Optional.of(customRole));
        given(roleRepository.existsAssignedRole(2L)).willReturn(true);

        assertThatThrownBy(() -> roleService.deleteRole(2L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Role assigned to users cannot be deleted");

        verify(roleRepository, never()).delete(customRole);
    }

    private RoleDTO roleDTO(String roleName) {
        RoleDTO roleDTO = new RoleDTO();
        roleDTO.setRoleName(roleName);
        return roleDTO;
    }
}