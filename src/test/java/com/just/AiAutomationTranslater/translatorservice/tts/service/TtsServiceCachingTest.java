package com.just.AiAutomationTranslater.translatorservice.tts.service;

import com.just.AiAutomationTranslater.translatorservice.ai.quota.AiQuotaService;
import com.just.AiAutomationTranslater.translatorservice.common.language.Language;
import com.just.AiAutomationTranslater.translatorservice.config.CacheConfig;
import com.just.AiAutomationTranslater.translatorservice.tts.ai.TtsAiClient;
import com.just.AiAutomationTranslater.translatorservice.tts.dto.TtsRequest;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.support.ResourceBundleMessageSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class TtsServiceCachingTest {

    private static final String DEFAULT_VOICE_ID = "JBFqnCBsd6RMkjVDRZzb";

    @Test
    void generateSpeech_preservesTextCaseInCacheKey() {
        TtsAiClient aiClient = mock(TtsAiClient.class);
        byte[] uppercaseAudio = {1};
        byte[] lowercaseAudio = {2};
        given(aiClient.synthesize("US", DEFAULT_VOICE_ID)).willReturn(uppercaseAudio);
        given(aiClient.synthesize("us", DEFAULT_VOICE_ID)).willReturn(lowercaseAudio);

        try (AnnotationConfigApplicationContext context = serviceContext(aiClient)) {
            TtsService service = context.getBean(TtsService.class);

            assertThat(service.generateSpeech(request("US", Language.ENGLISH))).isSameAs(uppercaseAudio);
            assertThat(service.generateSpeech(request("us", Language.ENGLISH))).isSameAs(lowercaseAudio);
        }

        verify(aiClient).synthesize("US", DEFAULT_VOICE_ID);
        verify(aiClient).synthesize("us", DEFAULT_VOICE_ID);
    }

    @Test
    void generateSpeech_doesNotCreateSeparateCacheEntriesForUnusedLanguage() {
        TtsAiClient aiClient = mock(TtsAiClient.class);
        byte[] audio = {3};
        given(aiClient.synthesize("hello", DEFAULT_VOICE_ID)).willReturn(audio);

        try (AnnotationConfigApplicationContext context = serviceContext(aiClient)) {
            TtsService service = context.getBean(TtsService.class);

            assertThat(service.generateSpeech(request("hello", Language.ENGLISH))).isSameAs(audio);
            assertThat(service.generateSpeech(request("hello", Language.FRENCH))).isSameAs(audio);
        }

        verify(aiClient, times(1)).synthesize("hello", DEFAULT_VOICE_ID);
    }

    private AnnotationConfigApplicationContext serviceContext(TtsAiClient aiClient) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.register(CacheConfig.class, TtsService.class);
        context.registerBean(TtsAiClient.class, () -> aiClient);
        context.registerBean(AiQuotaService.class, () -> mock(AiQuotaService.class));
        context.registerBean(ResourceBundleMessageSource.class, () -> {
            ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
            messageSource.setBasename("languages.messages");
            messageSource.setDefaultEncoding("UTF-8");
            return messageSource;
        });
        context.refresh();
        return context;
    }

    private TtsRequest request(String text, Language language) {
        TtsRequest request = new TtsRequest();
        request.setText(text);
        request.setLanguage(language);
        return request;
    }
}