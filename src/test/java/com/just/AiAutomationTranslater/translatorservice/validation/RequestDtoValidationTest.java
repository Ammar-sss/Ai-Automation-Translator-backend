package com.just.AiAutomationTranslater.translatorservice.validation;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.RegisterRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.DeleteMyAccountRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.SocialLoginRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.SocialNonceRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.VerifyEmailRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.dto.RoleDTO;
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
        SaveTermRequest request = new SaveTermRequest(
                "term\u0000word", null, null, null, Set.of("definition\u0000text"), null);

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

    @Test
    void emailVerificationPasswordMustBePresentAndWithinBcryptByteLimit() {
        VerifyEmailRequest blankPassword = verificationRequest(" ");
        VerifyEmailRequest oversizedPassword = verificationRequest("A".repeat(73));

        assertThat(validator.validate(blankPassword))
                .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString()).isEqualTo("password"));
        assertThat(validator.validate(oversizedPassword))
                .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString()).isEqualTo("password"));
    }

    @Test
    void accountDeletionPasswordIsOptionalButBoundedWhenProvided() {
        DeleteMyAccountRequest missingPassword = deletionRequest(null);
        DeleteMyAccountRequest blankPassword = deletionRequest(" ");
        DeleteMyAccountRequest oversizedPassword = deletionRequest("A".repeat(73));

        assertThat(validator.validate(missingPassword)).isEmpty();
        assertThat(validator.validate(blankPassword)).isEmpty();
        assertThat(validator.validate(oversizedPassword))
                .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString()).isEqualTo("password"));
    }

    @Test
    void socialAuthAcceptsOnlyGoogleProvider() {
        SocialNonceRequest nonceRequest = new SocialNonceRequest();
        nonceRequest.setProvider("apple");
        SocialLoginRequest loginRequest = new SocialLoginRequest();
        loginRequest.setProvider("apple");
        loginRequest.setIdToken("provider-token");
        loginRequest.setNonce("server-nonce");

        assertThat(validator.validate(nonceRequest))
                .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString()).isEqualTo("provider"));
        assertThat(validator.validate(loginRequest))
                .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString()).isEqualTo("provider"));
    }

    private DeleteMyAccountRequest deletionRequest(String password) {
        DeleteMyAccountRequest request = new DeleteMyAccountRequest();
        request.setPassword(password);
        return request;
    }

    private VerifyEmailRequest verificationRequest(String password) {
        VerifyEmailRequest request = new VerifyEmailRequest();
        request.setEmail("user@example.com");
        request.setCode("123456");
        request.setPassword(password);
        return request;
    }
}
