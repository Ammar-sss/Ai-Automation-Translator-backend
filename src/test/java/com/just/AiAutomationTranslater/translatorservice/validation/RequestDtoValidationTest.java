package com.just.AiAutomationTranslater.translatorservice.validation;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.RegisterRequest;
import com.just.AiAutomationTranslater.translatorservice.role.dto.RoleDTO;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.SaveTermRequest;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static jakarta.validation.Validation.buildDefaultValidatorFactory;
import static org.assertj.core.api.Assertions.assertThat;

class RequestDtoValidationTest {

    private ValidatorFactory validatorFactory;
    private Validator validator;

    @BeforeEach
    void setUp() {
        validatorFactory = buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterEach
    void tearDown() {
        validatorFactory.close();
    }

    @Test
    void roleNameRejectsOverlongAndNullContainingValues() {
        RoleDTO tooLong = new RoleDTO();
        tooLong.setRoleName("R".repeat(256));
        RoleDTO containingNull = new RoleDTO();
        containingNull.setRoleName("ROLE\u0000ADMIN");

        assertThat(validator.validate(tooLong))
                .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString()).isEqualTo("roleName"));
        assertThat(validator.validate(containingNull))
                .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString()).isEqualTo("roleName"));
    }

    @Test
    void freeTextFieldsRejectNullCharacters() {
        SaveTermRequest request = new SaveTermRequest();
        request.setTermWord("term\u0000word");
        request.setTermDefinitions(Set.of("definition\u0000text"));

        assertThat(validator.validate(request))
                .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString()).isEqualTo("termWord"))
                .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString())
                        .startsWith("termDefinitions"));
    }

    @Test
    void registrationUsernameRejectsNullCharacters() {
        RegisterRequest request = new RegisterRequest();
        request.setUsername("user\u0000name");
        request.setEmail("user@example.com");
        request.setPassword("ValidPass123!");

        assertThat(validator.validate(request))
                .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString()).isEqualTo("username"));
    }
}
