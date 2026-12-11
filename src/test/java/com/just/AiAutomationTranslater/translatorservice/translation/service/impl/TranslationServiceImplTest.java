package com.just.AiAutomationTranslater.translatorservice.translation.service.impl;

import com.just.AiAutomationTranslater.translatorservice.enums.Language;
import com.just.AiAutomationTranslater.translatorservice.translation.ai.TranslationAiClient;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.AiResponse;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.TranslateRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class TranslationServiceImplTest {

    @Mock
    private TranslationAiClient aiClient;

    @InjectMocks
    private TranslationServiceImpl translationService;

    @Test
    void translate_trimsTermAndForwardsLanguageSelection() {
        TranslateRequest request = request("  hello  ", Language.ENGLISH, Language.FRENCH);
        AiResponse expected = AiResponse.builder()
                .termWord("hello")
                .termDefinitions(Set.of("bonjour"))
                .build();
        given(aiClient.translate(any(TranslateRequest.class))).willReturn(expected);

        AiResponse result = translationService.translate(request);

        ArgumentCaptor<TranslateRequest> requestCaptor = ArgumentCaptor.forClass(TranslateRequest.class);
        verify(aiClient).translate(requestCaptor.capture());
        assertThat(requestCaptor.getValue().getTermWord()).isEqualTo("hello");
        assertThat(requestCaptor.getValue().getSourceLanguage()).isEqualTo(Language.ENGLISH);
        assertThat(requestCaptor.getValue().getTargetLanguage()).isEqualTo(Language.FRENCH);
        assertThat(requestCaptor.getValue()).isNotSameAs(request);
        assertThat(request.getTermWord()).isEqualTo("  hello  ");
        assertThat(result).isSameAs(expected);
    }

    private TranslateRequest request(String term, Language source, Language target) {
        TranslateRequest request = new TranslateRequest();
        request.setTermWord(term);
        request.setSourceLanguage(source);
        request.setTargetLanguage(target);
        return request;
    }
}