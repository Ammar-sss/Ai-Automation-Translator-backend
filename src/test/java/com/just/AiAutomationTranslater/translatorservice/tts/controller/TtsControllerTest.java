package com.just.AiAutomationTranslater.translatorservice.tts.controller;

import com.just.AiAutomationTranslater.translatorservice.enums.Language;
import com.just.AiAutomationTranslater.translatorservice.exceptions.GlobalExceptionsHandler;
import com.just.AiAutomationTranslater.translatorservice.exceptions.TtsException;
import com.just.AiAutomationTranslater.translatorservice.tts.dto.TtsRequest;
import com.just.AiAutomationTranslater.translatorservice.tts.service.TtsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.util.Locale;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.containsString;

@ExtendWith(MockitoExtension.class)
class TtsControllerTest {

    @Mock
    private TtsService ttsService;

    @InjectMocks
    private TtsController ttsController;

    private MockMvc mockMvc;
    private LocalValidatorFactoryBean validator;

    @BeforeEach
    void setUp() {
        validator = new LocalValidatorFactoryBean();
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        validator.setValidationMessageSource(messageSource);
        validator.afterPropertiesSet();
        mockMvc = MockMvcBuilders.standaloneSetup(ttsController)
                .setValidator(validator)
                .setControllerAdvice(new GlobalExceptionsHandler(messageSource))
                .build();
    }

    @AfterEach
    void tearDown() {
        validator.close();
    }

    @Test
    void synthesize_returnsMp3Audio() throws Exception {
        byte[] audio = {1, 2, 3};
        given(ttsService.generateSpeech(any(TtsRequest.class))).willReturn(audio);

        mockMvc.perform(post("/api/v1/tts/synthesize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"text":"hello","language":"ENGLISH","voiceId":"voice123"}
                                """))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.valueOf("audio/mpeg")))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"speech.mp3\""))
                .andExpect(content().bytes(audio));

        verify(ttsService).generateSpeech(any(TtsRequest.class));
    }

    @Test
    void synthesize_rejectsInvalidRequestWithoutCallingService() throws Exception {
        mockMvc.perform(post("/api/v1/tts/synthesize")
                        .locale(Locale.forLanguageTag("ar"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.valueOf("audio/mpeg"))
                        .content("""
                                {"text":" ","language":"ENGLISH"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.message", containsString("النص مطلوب")));

        verifyNoInteractions(ttsService);
    }

    @Test
    void stream_returnsMp3AndForwardsRequestBody() throws Exception {
        byte[] audio = {4, 5, 6};
        given(ttsService.generateSpeech(any(TtsRequest.class))).willReturn(audio);

        mockMvc.perform(post("/api/v1/tts/stream")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"text":"hello","language":"ENGLISH","voiceId":"voice123"}
                                """))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.valueOf("audio/mpeg")))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"speech.mp3\""))
                .andExpect(content().bytes(audio));

        verify(ttsService).generateSpeech(org.mockito.ArgumentMatchers.argThat(request ->
                "hello".equals(request.getText())
                        && request.getLanguage() == Language.ENGLISH
                        && "voice123".equals(request.getVoiceId())));
    }

    @Test
    void stream_rejectsInvalidRequestWithoutCallingService() throws Exception {
        mockMvc.perform(post("/api/v1/tts/stream")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"text":"hello","language":"ENGLISH","voiceId":"invalid-voice"}
                                        """))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(ttsService);
    }

    @Test
    void stream_rejectsGetRequestsWithoutCallingService() throws Exception {
        mockMvc.perform(get("/api/v1/tts/stream")
                                .param("text", "private text")
                                .param("language", "ENGLISH"))
                        .andExpect(status().isMethodNotAllowed());

        verifyNoInteractions(ttsService);
    }

    @Test
    void synthesize_whenProviderFailsReturnsBadGateway() throws Exception {
        given(ttsService.generateSpeech(any(TtsRequest.class)))
                .willThrow(new TtsException("Speech synthesis temporarily unavailable"));

        mockMvc.perform(post("/api/v1/tts/synthesize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"text":"hello","language":"ENGLISH"}
                                """))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.statusCode").value(502))
                .andExpect(jsonPath("$.message").value("Speech synthesis temporarily unavailable"));
    }
}