package com.just.AiAutomationTranslater.translatorservice.authuser.controller;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.PasswordManagementService;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Locale;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class UserControllerTest {

    @Mock
    private UserService userService;

    @Mock
    private PasswordManagementService passwordManagementService;

    @Spy
    private ResourceBundleMessageSource messageSource = messageSource();

    @InjectMocks
    private UserController userController;

    private MockMvc mockMvc;

    private static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        return messageSource;
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(userController).build();
    }

    @Test
    void getProfile_whenArabicLocaleIsRequested_returnsArabicMessage() throws Exception {
        given(userService.getProfile()).willReturn(new UserDTO(1L, "user", "user@example.com", true));

        mockMvc.perform(get("/api/v1/users/me").locale(Locale.forLanguageTag("ar")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("تم استرداد الملف الشخصي للمستخدم بنجاح"));
    }
}