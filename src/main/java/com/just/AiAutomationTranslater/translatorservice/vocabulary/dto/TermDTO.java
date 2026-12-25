package com.just.AiAutomationTranslater.translatorservice.vocabulary.dto;

import com.just.AiAutomationTranslater.translatorservice.common.language.Language;

import java.util.Set;

public record TermDTO(
        Long id,
        String termWord,
        Language sourceLanguage,
        Language targetLanguage,
        Set<TermDefinitionDTO> termDefinitions,
        Set<ExampleDTO> termExamples,
        Set<ExampleTranslationDTO> exampleTranslations) {
}
