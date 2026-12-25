package com.just.AiAutomationTranslater.translatorservice.vocabulary.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.just.AiAutomationTranslater.translatorservice.common.language.Language;
import com.just.AiAutomationTranslater.translatorservice.exceptions.GlobalExceptionsHandler;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiErrorResponseFactory;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.TermDTO;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.SaveTermRequest;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.service.VocabularyService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.containsString;

@ExtendWith(MockitoExtension.class)
class VocabularyControllerTest {

    @Mock
    private VocabularyService vocabularyService;

    @Spy
    private ResourceBundleMessageSource messageSource = messageSource();

    @InjectMocks
    private VocabularyController vocabularyController;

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
        validator.setValidationMessageSource(messageSource);
        validator.afterPropertiesSet();
        mockMvc = MockMvcBuilders.standaloneSetup(vocabularyController)
                .setValidator(validator)
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .setControllerAdvice(new GlobalExceptionsHandler(
                        messageSource, new ApiErrorResponseFactory(new ObjectMapper(), messageSource)))
                .build();
    }

    @AfterEach
    void tearDown() {
        validator.close();
    }

    @Test
    void confirmTermSave_returnsSuccessfulResponseEnvelope() throws Exception {
        TermDTO term = termDTO("hello");
        given(vocabularyService.confirmTermSave(any())).willReturn(term);

        mockMvc.perform(post("/api/v1/vocabulary")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"termWord":"hello","sourceLanguage":"ENGLISH","targetLanguage":"FRENCH",
                                 "termDefinitions":["greeting"],"exampleSentence":"hello there","exampleTranslation":"bonjour"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusCode").value(200))
                .andExpect(jsonPath("$.message").value("Term saved successfully"))
                .andExpect(jsonPath("$.data.termWord").value("hello"))
                .andExpect(jsonPath("$.data.termExamples").isArray())
                .andExpect(jsonPath("$.data.exampleTranslations").isArray());

        verify(vocabularyService).confirmTermSave(any());
    }

    @Test
    void confirmTermSave_whenArabicLocaleIsRequested_returnsArabicMessage() throws Exception {
        given(vocabularyService.confirmTermSave(any())).willReturn(termDTO("hello"));

        mockMvc.perform(post("/api/v1/vocabulary")
                        .locale(Locale.forLanguageTag("ar"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"termWord":"hello","sourceLanguage":"ENGLISH","targetLanguage":"FRENCH",
                                 "termDefinitions":["greeting"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("تم حفظ المصطلح بنجاح"));
    }

    @Test
    void confirmTermSave_rejectsInvalidRequestWithoutCallingService() throws Exception {
        mockMvc.perform(post("/api/v1/vocabulary")
                        .locale(Locale.forLanguageTag("ar"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"termWord":" ","sourceLanguage":"ENGLISH"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("المصطلح مطلوب")));

        verifyNoInteractions(vocabularyService);
    }

    @Test
    void getTermById_returnsTermResponseEnvelope() throws Exception {
        given(vocabularyService.getTermById(8L)).willReturn(termDTO("hello"));

        mockMvc.perform(get("/api/v1/vocabulary/8"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusCode").value(200))
                .andExpect(jsonPath("$.message").value("Term retrieved successfully by id"))
                .andExpect(jsonPath("$.data.termWord").value("hello"));

        verify(vocabularyService).getTermById(8L);
    }

    @Test
    void findTermByWordAndLanguages_returnsMatchingTermResponseEnvelope() throws Exception {
        given(vocabularyService.findTermByWordAndLanguages(
                "hello", Language.ENGLISH, Language.FRENCH)).willReturn(termDTO("hello"));

        mockMvc.perform(get("/api/v1/vocabulary/match")
                        .queryParam("termWord", "hello")
                        .queryParam("sourceLanguage", "ENGLISH")
                        .queryParam("targetLanguage", "FRENCH"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusCode").value(200))
                .andExpect(jsonPath("$.message").value("Matching term retrieved successfully"))
                .andExpect(jsonPath("$.data.termWord").value("hello"));

        verify(vocabularyService).findTermByWordAndLanguages(
                "hello", Language.ENGLISH, Language.FRENCH);
    }

    @Test
    void updateTermById_returnsUpdatedTermResponseEnvelope() throws Exception {
        given(vocabularyService.updateTerm(org.mockito.ArgumentMatchers.eq(8L), any(SaveTermRequest.class)))
                .willReturn(termDTO("hello"));

        mockMvc.perform(put("/api/v1/vocabulary/8")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"termWord":"hello","sourceLanguage":"ENGLISH","targetLanguage":"FRENCH",
                                 "termDefinitions":["greeting"],"exampleSentence":"hello there","exampleDefinition":"bonjour"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusCode").value(200))
                .andExpect(jsonPath("$.message").value("Term updated successfully"))
                .andExpect(jsonPath("$.data.id").value(8))
                .andExpect(jsonPath("$.data.termWord").value("hello"));

        verify(vocabularyService).updateTerm(org.mockito.ArgumentMatchers.eq(8L), any(SaveTermRequest.class));
    }

    @Test
    void getAllTerms_usesDocumentedDefaultPagination() throws Exception {
        given(vocabularyService.getAllTerms(any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(termDTO("hello")),
                        PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "id")), 1));

        mockMvc.perform(get("/api/v1/vocabulary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].termWord").value("hello"));

        verify(vocabularyService).getAllTerms(org.mockito.ArgumentMatchers.argThat(pageable ->
                pageable.getPageNumber() == 0
                        && pageable.getPageSize() == 20
                        && pageable.getSort().getOrderFor("id").getDirection().isDescending()));
    }

    @Test
    void deleteTermById_returnsSuccessfulMessageEnvelope() throws Exception {
        mockMvc.perform(delete("/api/v1/vocabulary/8"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusCode").value(200))
                .andExpect(jsonPath("$.message").value("Term deleted successfully by id"));

        verify(vocabularyService).deleteTermById(8L);
    }

    private TermDTO termDTO(String termWord) {
        return new TermDTO(8L, termWord, Language.ENGLISH, Language.FRENCH,
                Set.of(), Set.of(), Set.of());
    }
}