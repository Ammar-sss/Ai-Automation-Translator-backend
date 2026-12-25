package com.just.AiAutomationTranslater.translatorservice.vocabulary.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.just.AiAutomationTranslater.translatorservice.common.language.Language;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Set;

public record SaveTermRequest(
        @NotBlank(message = "{validation.vocabulary.term.required}")
        @Size(max = 255, message = "{validation.vocabulary.term.too.long}")
        @Pattern(regexp = "^[^\\x00]*$", message = "{validation.vocabulary.term.null.character}")
        String termWord,
        @NotNull(message = "{validation.source.language.required}")
        Language sourceLanguage,
        @NotNull(message = "{validation.target.language.required}")
        Language targetLanguage,
        @Size(max = 255, message = "{validation.vocabulary.example.too.long}")
        @Pattern(regexp = "^[^\\x00]*$", message = "{validation.vocabulary.example.null.character}")
        String exampleSentence,
        @Size(max = 10, message = "{validation.vocabulary.definitions.too.many}")
        Set<@NotBlank(message = "{validation.vocabulary.definition.required}")
            @Size(max = 255, message = "{validation.vocabulary.definition.too.long}")
            @Pattern(regexp = "^[^\\x00]*$", message = "{validation.vocabulary.definition.null.character}") String> termDefinitions,
        @Size(max = 255, message = "{validation.vocabulary.example.too.long}")
        @Pattern(regexp = "^[^\\x00]*$", message = "{validation.vocabulary.example.null.character}")
        @JsonAlias("exampleDefinition")
        String exampleTranslation) {
}