package com.just.AiAutomationTranslater.translatorservice.vocabulary.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import com.just.AiAutomationTranslater.translatorservice.enums.Language;
import java.util.Set;

@Data
public class SaveTermRequest {
    @NotBlank
    @Size(max = 255)
    @Pattern(regexp = "^[^\\x00]*$")
    private String termWord;
    @NotNull
    private Language sourceLanguage;
    @NotNull
    private Language targetLanguage;
    @Size(max = 255)
    @Pattern(regexp = "^[^\\x00]*$")
    private String exampleSentence;
    @Size(max = 10)
    private Set<@NotBlank @Size(max = 255) @Pattern(regexp = "^[^\\x00]*$") String> termDefinitions;
    @Size(max = 255)
    @Pattern(regexp = "^[^\\x00]*$")
    private String exampleDefinition;
}