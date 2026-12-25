package com.just.AiAutomationTranslater.translatorservice.authuser.controller;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.LoginRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.LoginResponse;
import com.just.AiAutomationTranslater.translatorservice.authuser.dto.RegisterRequest;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.EmailVerificationService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.AuthService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.PasswordManagementService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.RefreshTokenService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.util.Locale;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    @Mock
    private AuthService authService;

    @Mock
    private EmailVerificationService emailVerificationService;

    @Mock
    private RefreshTokenService refreshTokenService;

    @Mock
    private PasswordManagementService passwordManagementService;

    @Spy
    private ResourceBundleMessageSource messageSource = messageSource();

    @InjectMocks
    private AuthController authController;

    private MockMvc mockMvc;
    private LocalValidatorFactoryBean validator;

    private static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        return messageSource;
    }

    @BeforeEach
    void setUp() {
        validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mockMvc = MockMvcBuilders.standaloneSetup(authController)
                .setValidator(validator)
                .build();
    }

    @AfterEach
    void tearDown() {
        validator.close();
    }

    @Test
    void login_whenRequestIsValid_returnsLoginResponse() throws Exception {
        LoginResponse loginResponse = new LoginResponse();
        loginResponse.setToken("access-token");
        given(authService.login(any(LoginRequest.class))).willReturn(loginResponse);

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"test@example.com","password":"Password123!"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusCode").value(200))
                .andExpect(jsonPath("$.message").value("Login Successful"))
                .andExpect(jsonPath("$.data.token").value("access-token"));

        verify(authService).login(any(LoginRequest.class));
    }

    @Test
    void login_whenArabicLocaleIsRequested_returnsArabicMessage() throws Exception {
        LoginResponse loginResponse = new LoginResponse();
        given(authService.login(any(LoginRequest.class))).willReturn(loginResponse);

        mockMvc.perform(post("/api/v1/auth/login")
                        .locale(Locale.forLanguageTag("ar"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"test@example.com","password":"Password123!"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("تم تسجيل الدخول بنجاح"));
    }

    @Test
    void register_whenRequestIsValid_returnsGenericAcceptedResponse() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"testuser","email":"test@example.com","password":"Password123!"}
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.statusCode").value(202))
                .andExpect(jsonPath("$.message")
                        .value("If this address can be registered, verification instructions will be sent."))
                .andExpect(jsonPath("$.data").doesNotExist());

        verify(authService).register(any(RegisterRequest.class));
    }

    @Test
    void refresh_whenRequestIsValid_usesRefreshTokenService() throws Exception {
        LoginResponse response = new LoginResponse();
        response.setToken("new-access-token");
        given(refreshTokenService.refreshToken("refresh-token")).willReturn(response);

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"refresh-token"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").value("new-access-token"));

        verify(refreshTokenService).refreshToken("refresh-token");
    }

    @Test
    void verifyEmail_whenRequestIsValid_usesEmailVerificationService() throws Exception {
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"test@example.com","code":"123456","password":"Password123!"}
                                """))
                .andExpect(status().isOk());

        verify(emailVerificationService).verifyEmail(any());
    }

    @Test
    void verifyEmail_whenPasswordIsMissing_returnsBadRequestWithoutCallingService() throws Exception {
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"test@example.com","code":"123456"}
                                """))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(emailVerificationService);
    }

    @Test
    void refresh_whenTokenExceedsMaximumLength_returnsBadRequestWithoutCallingService() throws Exception {
        String oversizedToken = "x".repeat(4097);

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + oversizedToken + "\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(refreshTokenService);
    }

    @Test
    void login_whenRequestIsInvalid_returnsBadRequestWithoutCallingService() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"not-an-email","password":""}
                                """))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(authService, emailVerificationService, refreshTokenService, passwordManagementService);
    }
}