package com.just.AiAutomationTranslater.translatorservice.translation.service;

import com.just.AiAutomationTranslater.translatorservice.common.language.Language;
import com.just.AiAutomationTranslater.translatorservice.ai.quota.AiQuotaService;
import com.just.AiAutomationTranslater.translatorservice.exceptions.TranslationAiException;
import com.just.AiAutomationTranslater.translatorservice.translation.ai.TranslationAiClient;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.AiResponse;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.TranslateRequest;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.TranslationResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class TranslationServiceTest {

    @Mock
    private TranslationAiClient aiClient;

    @Mock
    private AiQuotaService aiQuotaService;

    private TranslationService translationService;

    @BeforeEach
    void setUp() {
        translationService = new TranslationService(
                aiClient, aiQuotaService, new TranslationResponseValidator());
    }

    @Test
    void translate_trimsTermAndForwardsLanguageSelection() {
        TranslateRequest request = request("  hello  ", Language.ENGLISH, Language.FRENCH);
        AiResponse expected = AiResponse.builder()
                .termWord("AI returned another term")
                .termDefinitions(List.of("premier sens", "deuxième sens"))
                .build();
        given(aiClient.translate(any(TranslateRequest.class))).willReturn(expected);

        TranslationResponse result = translationService.translate(request);

        ArgumentCaptor<TranslateRequest> requestCaptor = ArgumentCaptor.forClass(TranslateRequest.class);
        verify(aiClient).translate(requestCaptor.capture());
        assertThat(requestCaptor.getValue().getTermWord()).isEqualTo("hello");
        assertThat(requestCaptor.getValue().getSourceLanguage()).isEqualTo(Language.ENGLISH);
        assertThat(requestCaptor.getValue().getTargetLanguage()).isEqualTo(Language.FRENCH);
        assertThat(requestCaptor.getValue()).isNotSameAs(request);
        assertThat(request.getTermWord()).isEqualTo("  hello  ");
        assertThat(result.termWord()).isEqualTo("hello");
        assertThat(result.termDefinitions()).containsExactly("premier sens", "deuxième sens");
        verify(aiQuotaService).consumeTranslationDailyQuota();
        verify(aiQuotaService, never()).refundTranslationDailyQuota();
    }

    @Test
    void translate_refundsQuotaWhenAiResponseIsInvalid() {
        given(aiClient.translate(any(TranslateRequest.class)))
                .willThrow(new TranslationAiException("translation.ai.unavailable"));

        assertThatThrownBy(() -> translationService.translate(
                request("hello", Language.ENGLISH, Language.FRENCH)))
                .isInstanceOf(TranslationAiException.class)
                .hasMessage("translation.ai.unavailable");

        verify(aiQuotaService).consumeTranslationDailyQuota();
        verify(aiQuotaService).refundTranslationDailyQuota();
    }

    @Test
    void translate_doesNotRefundQuotaWhenTermIsUnrecognized() {
        given(aiClient.translate(any(TranslateRequest.class))).willReturn(AiResponse.builder()
                .termDefinitions(List.of(" UNRECOGNIZED "))
                .build());

        assertThatThrownBy(() -> translationService.translate(
                request("hello", Language.ENGLISH, Language.FRENCH)))
                .hasMessage("translation.term.unrecognized");

        verify(aiQuotaService).consumeTranslationDailyQuota();
        verify(aiQuotaService, never()).refundTranslationDailyQuota();
    }

    private TranslateRequest request(String term, Language source, Language target) {
        TranslateRequest request = new TranslateRequest();
        request.setTermWord(term);
        request.setSourceLanguage(source);
        request.setTargetLanguage(target);
        return request;
    }
}