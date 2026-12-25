package com.just.AiAutomationTranslater.translatorservice.authuser.security;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.entity.Role;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AuthUserTest {

    @Test
    void getAuthorities_collapsesPrefixedAndUnprefixedRoleAliases() {
        User user = User.builder()
                .roles(Set.of(
                        Role.builder().id(1L).roleName("EDITOR").build(),
                        Role.builder().id(2L).roleName("ROLE_EDITOR").build()))
                .build();

        var authorities = AuthUser.builder().user(user).build().getAuthorities();

        assertThat(authorities).extracting("authority").containsExactly("ROLE_EDITOR");
    }
}