package com.just.AiAutomationTranslater.translatorservice.translation.dto;

import java.util.List;

public record TranslationResponse(
        String termWord,
        String exampleSentence,
        List<String> termDefinitions,
        String exampleDefinition) {
}