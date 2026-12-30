package com.just.AiAutomationTranslater.translatorservice.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.just.AiAutomationTranslater.translatorservice.authuser.controller.AdminController;
import com.just.AiAutomationTranslater.translatorservice.authuser.controller.AuthController;
import com.just.AiAutomationTranslater.translatorservice.authuser.controller.UserController;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.LoginResponse;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.AuthService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.EmailVerificationService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.PasswordManagementService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.RefreshTokenService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.UserService;
import com.just.AiAutomationTranslater.translatorservice.config.JacksonConfig;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiErrorResponseFactory;
import com.just.AiAutomationTranslater.translatorservice.exceptions.ConflictException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.RateLimitUnavailableException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.TranslationAiException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.TtsException;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.controller.RoleController;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.dto.RoleDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.service.impl.RoleServiceImpl;
import com.just.AiAutomationTranslater.translatorservice.security.AuthFilter;
import com.just.AiAutomationTranslater.translatorservice.security.CurrentUser;
import com.just.AiAutomationTranslater.translatorservice.security.ratelimit.ConcurrencyBulkheadFilter;
import com.just.AiAutomationTranslater.translatorservice.security.CustomAccessDenialHandler;
import com.just.AiAutomationTranslater.translatorservice.security.CustomAuthenticationEntryPoint;
import com.just.AiAutomationTranslater.translatorservice.security.JwtService;
import com.just.AiAutomationTranslater.translatorservice.security.ratelimit.RateLimitFilter;
import com.just.AiAutomationTranslater.translatorservice.security.ratelimit.RedisRateLimiter;
import com.just.AiAutomationTranslater.translatorservice.security.SecurityConfig;
import com.just.AiAutomationTranslater.translatorservice.translation.controller.TranslateController;
import com.just.AiAutomationTranslater.translatorservice.translation.service.TranslationService;
import com.just.AiAutomationTranslater.translatorservice.tts.controller.TtsController;
import com.just.AiAutomationTranslater.translatorservice.tts.service.TtsService;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.controller.VocabularyController;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.service.VocabularyService;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.MalformedJwtException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

@WebMvcTest(controllers = {
        AuthController.class,
        UserController.class,
        AdminController.class,
        RoleController.class,
        VocabularyController.class,
        TranslateController.class,
        TtsController.class
})
@Import({
        JacksonConfig.class,
        ApiErrorResponseFactory.class,
        SecurityConfig.class,
        AuthFilter.class,
        RateLimitFilter.class,
        ConcurrencyBulkheadFilter.class,
        CustomAuthenticationEntryPoint.class,
        CustomAccessDenialHandler.class
})
@ActiveProfiles("test")
@DisplayName("Controller security and HTTP contract")
class ControllerSecurityWebMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private EmailVerificationService emailVerificationService;

    @MockitoBean
    private RefreshTokenService refreshTokenService;

    @MockitoBean
    private PasswordManagementService passwordManagementService;

    @MockitoBean
    private UserService userService;

    @MockitoBean
    private CurrentUser currentUser;

    @MockitoBean
    private RoleServiceImpl roleService;

    @MockitoBean
    private VocabularyService vocabularyService;

    @MockitoBean
    private TranslationService translationService;

    @MockitoBean
    private TtsService ttsService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserDetailsService userDetailsService;

    @MockitoBean
    private RedisRateLimiter redisRateLimiter;

    @BeforeEach
    void allowRateLimitedRequestsByDefault() {
        given(redisRateLimiter.consumeToken(anyString(), anyInt(), any(Duration.class)))
                .willReturn(new RedisRateLimiter.Consumption(true, 19, 0));
        given(redisRateLimiter.consumeDaily(anyString(), anyInt()))
                .willReturn(new RedisRateLimiter.Consumption(true, 99, Duration.ofDays(1).toMillis()));
    }

    @Test
    @DisplayName("Public registration and login return the custom response envelope")
    void publicAuthRoutesReturnEnvelope() throws Exception {
        LoginResponse loginResponse = new LoginResponse();
        loginResponse.setToken("access-token");
        loginResponse.setRefreshToken("refresh-token");
        loginResponse.setExpiresIn(900L);
        given(authService.login(any())).willReturn(loginResponse);

        MvcResult registration = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"alice","email":"alice@example.com","password":"StrongPass1!"}
                                """))
                .andReturn();
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","password":"StrongPass1!"}
                                """))
                .andReturn();

        assertThat(registration.getResponse().getStatus()).isEqualTo(202);
        assertThat(readJson(registration).path("statusCode").asInt()).isEqualTo(202);
        assertThat(readJson(registration).path("message").asText()).contains("verification");
        assertThat(login.getResponse().getStatus()).isEqualTo(200);
        assertThat(readJson(login).path("data").path("token").asText()).isEqualTo("access-token");
    }


    @Test
    @DisplayName("Password reset routes are public and keep reset requests generic")
    void passwordResetRoutesArePublic() throws Exception {
        MvcResult requestReset = mockMvc.perform(post("/api/v1/auth/password/forgot")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com"}
                                """))
                .andReturn();
        MvcResult reset = mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","code":"123456","newPassword":"NewPass1!"}
                                """))
                .andReturn();

        assertThat(requestReset.getResponse().getStatus()).isEqualTo(202);
        assertThat(readJson(requestReset).path("message").asText()).contains("If an account exists");
        assertThat(reset.getResponse().getStatus()).isEqualTo(200);
        verify(passwordManagementService).requestPasswordReset("alice@example.com");
        verify(passwordManagementService).resetPassword("alice@example.com", "123456", "NewPass1!");
    }

    @Test
    @DisplayName("Changing a password requires authentication")
    void passwordChangeRouteRequiresAuthentication() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/users/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"OldPass1!","newPassword":"NewPass1!"}
                                """))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        verifyNoInteractions(passwordManagementService);
    }

    @Test
    @DisplayName("Authenticated users can submit a password change")
    @WithMockUser(username = "user@example.com", roles = "USER")
    void authenticatedPasswordChangeDelegatesToPasswordService() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/users/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"OldPass1!","newPassword":"NewPass1!"}
                                """))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        verify(passwordManagementService).changePassword("OldPass1!", "NewPass1!");
    }

    @Test
    @DisplayName("Missing, oversized, and null-byte auth fields are rejected")
    void authValidationRejectsInvalidFields() throws Exception {
        MvcResult missing = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","password":"StrongPass1!"}
                                """))
                .andReturn();
        String oversizedUsername = "a".repeat(51);
        MvcResult oversized = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", oversizedUsername,
                                "email", "alice@example.com",
                                "password", "StrongPass1!"))))
                .andReturn();
        MvcResult nullByte = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "bad" + (char) 0 + "name",
                                "email", "alice@example.com",
                                "password", "StrongPass1!"))))
                .andReturn();

        assertThat(missing.getResponse().getStatus()).isEqualTo(400);
        assertThat(readJson(missing).path("statusCode").asInt()).isEqualTo(400);
        assertThat(oversized.getResponse().getStatus()).isEqualTo(400);
        assertThat(readJson(oversized).path("statusCode").asInt()).isEqualTo(400);
        assertThat(nullByte.getResponse().getStatus()).isEqualTo(400);
        assertThat(readJson(nullByte).path("statusCode").asInt()).isEqualTo(400);
    }

    @Test
    @WithMockUser
    void profileValidationRejectsNullByteUsername() throws Exception {
        MvcResult result = mockMvc.perform(put("/api/v1/users/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "bad" + (char) 0 + "name"))))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(readJson(result).path("statusCode").asInt()).isEqualTo(400);
    }

    @Test
    @DisplayName("Malformed JSON and invalid role DTOs map to the standard 400 envelope")
    @WithMockUser(roles = "ADMIN")
    void malformedJsonAndInvalidRoleAreBadRequests() throws Exception {
        MvcResult malformed = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andReturn();
        MvcResult invalidRole = mockMvc.perform(post("/api/v1/roles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"roleName":"   "}
                                """))
                .andReturn();

        assertThat(malformed.getResponse().getStatus()).isEqualTo(400);
        assertThat(readJson(malformed).path("message").asText()).isEqualTo("Malformed or invalid request body");
        assertThat(invalidRole.getResponse().getStatus()).isEqualTo(400);
        assertThat(readJson(invalidRole).path("statusCode").asInt()).isEqualTo(400);
    }

    @Test
    @DisplayName("Protected routes reject absent, malformed, and expired JWTs")
    void protectedRoutesRejectMissingTamperedAndExpiredTokens() throws Exception {
        given(jwtService.parseAccessClaims("tampered-token"))
                .willThrow(new MalformedJwtException("tampered"));
        given(jwtService.parseAccessClaims("expired-token"))
                .willThrow(new ExpiredJwtException(null, null, "expired"));

        MvcResult missing = mockMvc.perform(get("/api/v1/vocabulary"))
                .andReturn();
        MvcResult tampered = mockMvc.perform(get("/api/v1/vocabulary")
                        .header("Authorization", "Bearer tampered-token"))
                .andReturn();
        MvcResult expired = mockMvc.perform(get("/api/v1/vocabulary")
                        .header("Authorization", "Bearer expired-token"))
                .andReturn();

        assertThat(missing.getResponse().getStatus()).isEqualTo(401);
        assertThat(tampered.getResponse().getStatus()).isEqualTo(401);
        assertThat(expired.getResponse().getStatus()).isEqualTo(401);
        assertThat(readJson(tampered).path("statusCode").asInt()).isEqualTo(401);
    }

    @Test
    @DisplayName("Regular users cannot reach administrator endpoints")
    @WithMockUser(username = "user@example.com", roles = "USER")
    void regularUserIsForbiddenFromAdminController() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/admin/all"))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(readJson(result).path("statusCode").asInt()).isEqualTo(403);
        assertThat(readJson(result).path("message").asText()).isEqualTo("Access denied");
    }

    @Test
    @DisplayName("Only administrators can assign or remove user roles")
    @WithMockUser(roles = "ADMIN")
    void adminCanAssignAndRemoveUserRoles() throws Exception {
        MvcResult assigned = mockMvc.perform(put("/api/v1/admin/10/roles/3"))
                .andReturn();
        MvcResult removed = mockMvc.perform(delete("/api/v1/admin/10/roles/3"))
                .andReturn();

        assertThat(assigned.getResponse().getStatus()).isEqualTo(200);
        assertThat(readJson(assigned).path("message").asText()).isEqualTo("Role assigned to user successfully");
        assertThat(removed.getResponse().getStatus()).isEqualTo(200);
        assertThat(readJson(removed).path("message").asText()).isEqualTo("Role removed from user successfully");
        verify(userService).assignRole(10L, 3L);
        verify(userService).removeRole(10L, 3L);
    }

    @Test
    @DisplayName("Regular users cannot change user roles")
    @WithMockUser(username = "user@example.com", roles = "USER")
    void regularUserCannotChangeUserRoles() throws Exception {
        MvcResult result = mockMvc.perform(put("/api/v1/admin/10/roles/3"))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        verifyNoInteractions(userService);
    }

    @Test
    @DisplayName("An administrator can create a role with a 201 response envelope")
    @WithMockUser(roles = "ADMIN")
    void adminRoleCreationReturnsCreatedEnvelope() throws Exception {
        RoleDTO created = role("EDITOR");
        given(roleService.createRole(any(RoleDTO.class))).willReturn(created);

        MvcResult result = mockMvc.perform(post("/api/v1/roles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"roleName":"EDITOR"}
                                """))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(readJson(result).path("statusCode").asInt()).isEqualTo(201);
        assertThat(readJson(result).path("data").path("roleName").asText()).isEqualTo("EDITOR");
        verify(roleService).createRole(any(RoleDTO.class));
    }

    @Test
    @DisplayName("Vocabulary supports pageable query parameters and maps missing terms to 404")
    @WithMockUser(username = "user@example.com", roles = "USER")
    void vocabularyReturnsPageAndNotFoundEnvelope() throws Exception {
        given(vocabularyService.getAllTerms(any(Pageable.class))).willReturn(Page.empty());
        given(vocabularyService.getTermById(404L)).willThrow(new NotFoundException("Term not found"));

        MvcResult page = mockMvc.perform(get("/api/v1/vocabulary")
                        .queryParam("page", "2")
                        .queryParam("size", "7"))
                .andReturn();
        MvcResult missing = mockMvc.perform(get("/api/v1/vocabulary/404"))
                .andReturn();

        assertThat(page.getResponse().getStatus()).isEqualTo(200);
        assertThat(readJson(page).path("statusCode").asInt()).isEqualTo(200);
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(readJson(missing).path("message").asText()).isEqualTo("Term not found");
    }

    @Test
    @DisplayName("Duplicate role conflicts use the 409 response envelope")
    @WithMockUser(roles = "ADMIN")
    void duplicateRoleMapsToConflict() throws Exception {
        given(roleService.createRole(any(RoleDTO.class)))
                .willThrow(new ConflictException("Role already exists"));

        MvcResult result = mockMvc.perform(post("/api/v1/roles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"roleName":"EDITOR"}
                                """))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(readJson(result).path("statusCode").asInt()).isEqualTo(409);
    }

    @Test
    @DisplayName("Upstream translation failures map to 502")
    @WithMockUser(username = "user@example.com", roles = "USER")
    void translationFailureMapsToBadGateway() throws Exception {
        given(translationService.translate(any()))
                .willThrow(new TranslationAiException("Translation temporarily unavailable"));

        MvcResult result = mockMvc.perform(post("/api/v1/translate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"termWord":"hello","sourceLanguage":"ENGLISH","targetLanguage":"FRENCH"}
                                """))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(502);
        assertThat(readJson(result).path("statusCode").asInt()).isEqualTo(502);
    }

    @Test
    @DisplayName("TTS errors remain JSON when the client accepts audio/mpeg")
    @WithMockUser(username = "user@example.com", roles = "USER")
    void ttsErrorNegotiatesJsonForAudioAcceptHeader() throws Exception {
        given(ttsService.generateSpeech(any()))
                .willThrow(new TtsException("Speech synthesis temporarily unavailable"));

        MvcResult result = mockMvc.perform(post("/api/v1/tts/synthesize")
                        .accept(MediaType.valueOf("audio/mpeg"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"text":"hello","language":"ENGLISH"}
                                """))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(502);
        assertThat(result.getResponse().getContentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);
        assertThat(readJson(result).path("statusCode").asInt()).isEqualTo(502);
    }

    @Test
    @DisplayName("Redis outage fails closed with a 503 envelope")
    void redisOutageRejectsPublicAuthRequest() throws Exception {
        given(redisRateLimiter.consumeToken(anyString(), anyInt(), any(Duration.class)))
                .willThrow(new RateLimitUnavailableException(new IllegalStateException("redis offline")));

        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .servletPath("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","password":"StrongPass1!"}
                                """))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(503);
        assertThat(readJson(result).path("statusCode").asInt()).isEqualTo(503);
    }

    @Test
    @DisplayName("Authenticated users can read their own profile")
    @WithMockUser(username = "user@example.com", roles = "USER")
    void userProfileReturnsEnvelope() throws Exception {
        given(userService.getProfile()).willReturn(user("user@example.com"));

        MvcResult result = mockMvc.perform(get("/api/v1/users/me"))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(readJson(result).path("data").path("email").asText()).isEqualTo("user@example.com");
    }

    @Test
    @DisplayName("Authenticated users can delete their own account")
    @WithMockUser(username = "user@example.com", roles = "USER")
    void deleteMyAccountReturnsSuccessEnvelope() throws Exception {
        MvcResult result = mockMvc.perform(delete("/api/v1/users/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password":"CurrentPassword123!"}
                                """))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(readJson(result).path("statusCode").asInt()).isEqualTo(200);
        verify(userService).deleteMyAccount("CurrentPassword123!");
    }

    @Test
    @DisplayName("Account deletion forwards a blank password for account-specific checks")
    @WithMockUser(username = "user@example.com", roles = "USER")
    void deleteMyAccountForwardsBlankPasswordToService() throws Exception {
        MvcResult result = mockMvc.perform(delete("/api/v1/users/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"password":" "}
                                """))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        verify(userService).deleteMyAccount(" ");
    }

    @Test
    @DisplayName("Account deletion forwards a missing password for account-specific checks")
    @WithMockUser(username = "user@example.com", roles = "USER")
    void deleteMyAccountForwardsMissingPasswordToService() throws Exception {
        MvcResult result = mockMvc.perform(delete("/api/v1/users/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        verify(userService).deleteMyAccount(null);
    }

    @Test
    @DisplayName("Social identity linking requires authentication")
    void socialIdentityLinkRequiresAuthentication() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/social/link")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"provider":"google","idToken":"provider-id-token","nonce":"nonce"}
                                """))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        verifyNoInteractions(authService);
    }

    @Test
    @DisplayName("Deleting the current account requires authentication")
    void deleteMyAccountRequiresAuthentication() throws Exception {
        MvcResult result = mockMvc.perform(delete("/api/v1/users/me"))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
    }

    private JsonNode readJson(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsByteArray());
    }

    private static RoleDTO role(String name) {
        RoleDTO role = new RoleDTO();
        role.setRoleName(name);
        return role;
    }

    private static UserDTO user(String email) {
        UserDTO user = new UserDTO();
        user.setId(1L);
        user.setUsername("test-user");
        user.setEmail(email);
        user.setEnabled(true);
        return user;
    }
}