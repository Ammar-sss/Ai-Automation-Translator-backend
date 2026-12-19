package com.just.AiAutomationTranslater.translatorservice.authuser.controller;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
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
class AdminControllerTest {

    @Mock
    private UserService userService;

    @Spy
    private ResourceBundleMessageSource messageSource = messageSource();

    @InjectMocks
    private AdminController adminController;

    private MockMvc mockMvc;

    private static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        return messageSource;
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(adminController).build();
    }

    @Test
    void getUserById_whenArabicLocaleIsRequested_returnsArabicMessage() throws Exception {
        given(userService.getUserById(1L)).willReturn(new UserDTO(1L, "user", "user@example.com", true));

        mockMvc.perform(get("/api/v1/admin/1").locale(Locale.forLanguageTag("ar")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("تم استرداد المستخدم بنجاح"));
    }
}