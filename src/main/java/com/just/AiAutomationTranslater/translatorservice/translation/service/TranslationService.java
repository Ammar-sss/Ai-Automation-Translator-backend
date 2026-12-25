package com.just.AiAutomationTranslater.translatorservice.translation.service;

import com.just.AiAutomationTranslater.translatorservice.ai.quota.AiQuotaService;
import com.just.AiAutomationTranslater.translatorservice.common.cache.CacheNames;
import com.just.AiAutomationTranslater.translatorservice.exceptions.TranslationAiException;
import com.just.AiAutomationTranslater.translatorservice.translation.ai.TranslationAiClient;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.AiResponse;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.TranslateRequest;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.TranslationResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class TranslationService {

    private final TranslationAiClient aiClient;
    private final AiQuotaService aiQuotaService;
    private final TranslationResponseValidator responseValidator;

    @Cacheable(cacheNames = CacheNames.TRANSLATIONS,
            sync = true,
            key = "#request.termWord.trim() + ':' + #request.sourceLanguage.name() + ':' + #request.targetLanguage.name()")
    public TranslationResponse translate(TranslateRequest request) {
        TranslateRequest aiRequest = new TranslateRequest();
        aiRequest.setTermWord(request.getTermWord().trim());
        aiRequest.setSourceLanguage(request.getSourceLanguage());
        aiRequest.setTargetLanguage(request.getTargetLanguage());

        aiQuotaService.consumeTranslationDailyQuota();
        try {
            AiResponse aiResponse = aiClient.translate(aiRequest);
            return responseValidator.toPublicResponse(aiResponse, aiRequest.getTermWord());
        } catch (TranslationAiException e) {
            aiQuotaService.refundTranslationDailyQuota();
            throw e;
        }
    }
}
