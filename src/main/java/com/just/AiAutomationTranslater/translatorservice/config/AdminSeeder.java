package com.just.AiAutomationTranslater.translatorservice.config;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.security.PasswordPolicy;
import com.just.AiAutomationTranslater.translatorservice.exceptions.BadRequestException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import com.just.AiAutomationTranslater.translatorservice.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.role.repository.RoleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

@Component
@RequiredArgsConstructor
@Slf4j
public class AdminSeeder implements ApplicationRunner {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final Environment environment;

    @Value("${app.admin.username}")
    private String adminUsername;

    @Value("${app.admin.email}")
    private String adminEmail;

    @Value("${app.admin.password}")
    private String adminPassword;


    @Override
    public void run(@NonNull ApplicationArguments args) {
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            validateProductionAdminPassword();
        }
        if (adminEmail.isBlank() || adminPassword.isBlank()) return;

        String email = adminEmail.trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmail(email)) return;

        Role adminRole = roleRepository.findByRoleName("ADMIN")
                .orElseThrow(() -> new NotFoundException("Admin role not found"));

        Role userRole = roleRepository.findByRoleName("USER")
                .orElseThrow(() -> new NotFoundException("USER role not found"));

        User admin = User.builder()
                .username(adminUsername)
                .email(email)
                .password(passwordEncoder.encode(adminPassword))
                .emailVerified(true)
                .roles(new HashSet<>(Set.of(adminRole, userRole)))
                .build();

        userRepository.save(admin);
    }

    private void validateProductionAdminPassword() {
        if (adminEmail.isBlank() || adminPassword.isBlank()
                || Set.of("change_me", "password", "admin", "changeme",
                        "replace-with-a-strong-local-password")
                .contains(adminPassword.toLowerCase(Locale.ROOT))) {
            throw new IllegalStateException("Production admin credentials must be explicitly configured");
        }
        try {
            PasswordPolicy.validate(adminPassword);
        } catch (BadRequestException ex) {
            throw new IllegalStateException("Production admin password does not meet the password policy", ex);
        }
    }
}
