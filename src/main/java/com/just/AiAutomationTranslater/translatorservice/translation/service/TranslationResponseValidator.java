package com.just.AiAutomationTranslater.translatorservice.translation.service;

import com.just.AiAutomationTranslater.translatorservice.exceptions.TranslationAiException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnrecognizedTermException;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.AiResponse;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.TranslationResponse;
import org.springframework.stereotype.Component;

@Component
public class TranslationResponseValidator {

    private static final String UNRECOGNIZED = "UNRECOGNIZED";
    private static final int MAX_DEFINITIONS = 10;
    private static final int MAX_TEXT_LENGTH = 255;

    public TranslationResponse toPublicResponse(AiResponse response, String termWord) {
        if (response == null || response.getTermDefinitions() == null
                || response.getTermDefinitions().isEmpty()
                || response.getTermDefinitions().size() > MAX_DEFINITIONS
                || hasInvalidContent(response)) {
            throw new TranslationAiException("translation.ai.invalid.response");
        }

        if (response.getTermDefinitions().stream()
                .anyMatch(definition -> UNRECOGNIZED.equalsIgnoreCase(definition.trim()))) {
            throw new UnrecognizedTermException("translation.term.unrecognized");
        }

        return new TranslationResponse(
                termWord,
                response.getExampleSentence(),
                response.getTermDefinitions(),
                response.getExampleDefinition());
    }

    private static boolean hasInvalidContent(AiResponse response) {
        return response.getTermDefinitions().stream()
                .anyMatch(definition -> definition == null || definition.isBlank()
                        || definition.length() > MAX_TEXT_LENGTH)
                || isTooLong(response.getExampleSentence())
                || isTooLong(response.getExampleDefinition());
    }

    private static boolean isTooLong(String text) {
        return text != null && text.length() > MAX_TEXT_LENGTH;
    }
}