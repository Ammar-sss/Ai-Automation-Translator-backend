package com.just.AiAutomationTranslater.translatorservice.vocabulary.dto;

import com.just.AiAutomationTranslater.translatorservice.enums.Language;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.Set;

@Data
public class SaveTermRequest {
    @NotBlank(message = "{validation.vocabulary.term.required}")
    @Size(max = 255, message = "{validation.vocabulary.term.too.long}")
    @Pattern(regexp = "^[^\\x00]*$", message = "{validation.vocabulary.term.null.character}")
    private String termWord;
    @NotNull(message = "{validation.source.language.required}")
    private Language sourceLanguage;
    @NotNull(message = "{validation.target.language.required}")
    private Language targetLanguage;
    @Size(max = 255, message = "{validation.vocabulary.example.too.long}")
    @Pattern(regexp = "^[^\\x00]*$", message = "{validation.vocabulary.example.null.character}")
    private String exampleSentence;
    @Size(max = 10, message = "{validation.vocabulary.definitions.too.many}")
    private Set<@NotBlank(message = "{validation.vocabulary.definition.required}")
            @Size(max = 255, message = "{validation.vocabulary.definition.too.long}")
            @Pattern(regexp = "^[^\\x00]*$", message = "{validation.vocabulary.definition.null.character}") String> termDefinitions;
    @Size(max = 255, message = "{validation.vocabulary.example.too.long}")
    @Pattern(regexp = "^[^\\x00]*$", message = "{validation.vocabulary.example.null.character}")
    private String exampleDefinition;
}