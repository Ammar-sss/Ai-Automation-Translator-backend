package com.just.AiAutomationTranslater.translatorservice.translation.service.impl;

import com.just.AiAutomationTranslater.translatorservice.translation.ai.TranslationAiClient;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.AiResponse;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.TranslateRequest;
import com.just.AiAutomationTranslater.translatorservice.translation.service.TranslationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class TranslationServiceImpl implements TranslationService{

    private final TranslationAiClient aiClient;

    @Override
    public AiResponse translate(TranslateRequest request) {


        String requestedTerm = request.getTermWord().trim().toLowerCase();

        TranslateRequest aiRequest = new TranslateRequest();
        aiRequest.setTermWord(requestedTerm);
        aiRequest.setSourceLanguage(request.getSourceLanguage());
        aiRequest.setTargetLanguage(request.getTargetLanguage());

        return aiClient.translate(aiRequest);
    }
}
