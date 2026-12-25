package com.just.AiAutomationTranslater.translatorservice.authuser.seed;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.repository.RoleRepository;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.ApplicationArguments;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AdminSeederTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private Environment environment;

    @InjectMocks
    private AdminSeeder adminSeeder;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(adminSeeder, "adminUsername", "root");
        ReflectionTestUtils.setField(adminSeeder, "adminEmail", "admin@example.com");
        ReflectionTestUtils.setField(adminSeeder, "adminPassword", "secret");
    }

    @Test
    void run_whenEmailIsBlank_doesNotQueryOrCreateUser() {
        ReflectionTestUtils.setField(adminSeeder, "adminEmail", "  ");

        adminSeeder.run(mock(ApplicationArguments.class));

        verify(userRepository, never()).existsByEmail(anyString());
        verify(userRepository, never()).save(any(User.class));
        verify(roleRepository, never()).findByRoleName(anyString());
    }

    @Test
    void run_whenAdminAlreadyExists_usesNormalizedEmailAndDoesNotSeedAgain() {
        ReflectionTestUtils.setField(adminSeeder, "adminEmail", " ADMIN@EXAMPLE.COM ");
        given(userRepository.existsByEmail("admin@example.com")).willReturn(true);

        adminSeeder.run(mock(ApplicationArguments.class));

        verify(roleRepository, never()).findByRoleName(anyString());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void run_whenAdminDoesNotExist_savesVerifiedAdminWithEncodedPasswordAndBothRoles() {
        Role adminRole = Role.builder().roleName("ADMIN").build();
        Role userRole = Role.builder().roleName("USER").build();
        given(userRepository.existsByEmail("admin@example.com")).willReturn(false);
        given(roleRepository.findByRoleName("ADMIN")).willReturn(Optional.of(adminRole));
        given(roleRepository.findByRoleName("USER")).willReturn(Optional.of(userRole));
        given(passwordEncoder.encode("secret")).willReturn("encoded-secret");
        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);

        adminSeeder.run(mock(ApplicationArguments.class));

        verify(userRepository).save(userCaptor.capture());
        User savedAdmin = userCaptor.getValue();
        assertThat(savedAdmin.getUsername()).isEqualTo("root");
        assertThat(savedAdmin.getEmail()).isEqualTo("admin@example.com");
        assertThat(savedAdmin.getPassword()).isEqualTo("encoded-secret");
        assertThat(savedAdmin.isEmailVerified()).isTrue();
        assertThat(savedAdmin.getRoles()).containsExactlyInAnyOrder(adminRole, userRole);
    }

    @Test
    void run_whenAdminRoleIsMissing_failsWithoutCreatingUser() {
        given(userRepository.existsByEmail("admin@example.com")).willReturn(false);
        given(roleRepository.findByRoleName("ADMIN")).willReturn(Optional.empty());

        assertThatThrownBy(() -> adminSeeder.run(mock(ApplicationArguments.class)))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Admin role not found");

        verify(roleRepository, never()).findByRoleName("USER");
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void run_whenUserRoleIsMissing_failsWithoutCreatingUser() {
        given(userRepository.existsByEmail("admin@example.com")).willReturn(false);
        given(roleRepository.findByRoleName("ADMIN"))
                .willReturn(Optional.of(Role.builder().roleName("ADMIN").build()));
        given(roleRepository.findByRoleName("USER")).willReturn(Optional.empty());

        assertThatThrownBy(() -> adminSeeder.run(mock(ApplicationArguments.class)))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("USER role not found");

        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void run_inProductionRejectsPlaceholderAdminPassword() {
        given(environment.acceptsProfiles(any(Profiles.class))).willReturn(true);
        ReflectionTestUtils.setField(adminSeeder, "adminPassword", "change_me");

        assertThatThrownBy(() -> adminSeeder.run(mock(ApplicationArguments.class)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Production admin credentials must be explicitly configured");

        verify(userRepository, never()).existsByEmail(anyString());
    }

    @Test
    void run_inProductionRejectsWeakAdminPassword() {
        given(environment.acceptsProfiles(any(Profiles.class))).willReturn(true);
        ReflectionTestUtils.setField(adminSeeder, "adminPassword", "weakpassword");

        assertThatThrownBy(() -> adminSeeder.run(mock(ApplicationArguments.class)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Production admin password does not meet the password policy");

        verify(userRepository, never()).existsByEmail(anyString());
    }
}