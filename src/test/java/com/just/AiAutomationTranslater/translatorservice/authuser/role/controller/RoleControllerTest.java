package com.just.AiAutomationTranslater.translatorservice.authuser.role.controller;

import com.just.AiAutomationTranslater.translatorservice.authuser.role.dto.RoleDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.service.impl.RoleServiceImpl;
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

import java.util.List;
import java.util.Locale;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class RoleControllerTest {

    @Mock
    private RoleServiceImpl roleService;

    @Spy
    private ResourceBundleMessageSource messageSource = messageSource();

    @InjectMocks
    private RoleController roleController;

    private MockMvc mockMvc;

    private static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        return messageSource;
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(roleController).build();
    }

    @Test
    void getAllRoles_whenArabicLocaleIsRequested_returnsArabicMessage() throws Exception {
        RoleDTO role = new RoleDTO();
        role.setId(1L);
        role.setRoleName("EDITOR");
        given(roleService.getAllRoles()).willReturn(List.of(role));

        mockMvc.perform(get("/api/v1/roles").locale(Locale.forLanguageTag("ar")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("تم استرداد الأدوار بنجاح"))
                .andExpect(jsonPath("$.data[0].roleName").value("EDITOR"));
    }
}