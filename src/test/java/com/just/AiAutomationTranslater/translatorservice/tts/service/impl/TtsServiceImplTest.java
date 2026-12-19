package com.just.AiAutomationTranslater.translatorservice.tts.service.impl;

import com.just.AiAutomationTranslater.translatorservice.enums.Language;
import com.just.AiAutomationTranslater.translatorservice.exceptions.BadRequestException;
import com.just.AiAutomationTranslater.translatorservice.security.AiQuotaService;
import com.just.AiAutomationTranslater.translatorservice.tts.ai.TtsAiClient;
import com.just.AiAutomationTranslater.translatorservice.tts.dto.TtsRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TtsServiceImplTest {

    private static final String DEFAULT_VOICE_ID = "defaultVoice123";

    private final TtsAiClient ttsAiClient = mock(TtsAiClient.class);
    private final AiQuotaService aiQuotaService = mock(AiQuotaService.class);
    private final TtsServiceImpl ttsService = new TtsServiceImpl(ttsAiClient, aiQuotaService, messageSource());

    private static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        return messageSource;
    }

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(ttsService, "defaultVoiceId", DEFAULT_VOICE_ID);
        ReflectionTestUtils.setField(ttsService, "allowedVoiceIds", Set.of("allowedVoice123"));
    }

    @Test
    void generateSpeech_usesDefaultVoiceAndTrimsTextWhenVoiceIsMissing() {
        TtsRequest request = request("  hello there  ", null);
        byte[] expectedAudio = {1, 2, 3};
        when(ttsAiClient.synthesize("hello there", DEFAULT_VOICE_ID)).thenReturn(expectedAudio);

        byte[] result = ttsService.generateSpeech(request);

        assertThat(result).isSameAs(expectedAudio);
        verify(ttsAiClient).synthesize("hello there", DEFAULT_VOICE_ID);
        verify(aiQuotaService).consumeTtsDailyQuota();
    }

    @Test
    void generateSpeech_usesAllowedCustomVoice() {
        TtsRequest request = request("hello", "allowedVoice123");
        byte[] expectedAudio = {4, 5};
        when(ttsAiClient.synthesize("hello", "allowedVoice123")).thenReturn(expectedAudio);

        byte[] result = ttsService.generateSpeech(request);

        assertThat(result).isSameAs(expectedAudio);
        verify(ttsAiClient).synthesize("hello", "allowedVoice123");
    }

    @Test
    void generateSpeech_rejectsVoiceOutsideAllowlistWithoutCallingClient() {
        TtsRequest request = request("hello", "unknownVoice123");

        assertThatThrownBy(() -> ttsService.generateSpeech(request))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Voice not allowed");

        verifyNoInteractions(ttsAiClient);
        verifyNoInteractions(aiQuotaService);
    }

    @Test
    void generateSpeech_refundsQuotaWhenProviderFails() {
        when(ttsAiClient.synthesize("hello", DEFAULT_VOICE_ID))
                .thenThrow(new IllegalStateException("provider unavailable"));

        assertThatThrownBy(() -> ttsService.generateSpeech(request("hello", null)))
                .isInstanceOf(IllegalStateException.class);

        verify(aiQuotaService).consumeTtsDailyQuota();
        verify(aiQuotaService).refundTtsDailyQuota();
    }

    private TtsRequest request(String text, String voiceId) {
        TtsRequest request = new TtsRequest();
        request.setText(text);
        request.setLanguage(Language.ENGLISH);
        request.setVoiceId(voiceId);
        return request;
    }
}