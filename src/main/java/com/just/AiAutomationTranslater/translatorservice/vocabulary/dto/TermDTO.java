package com.just.AiAutomationTranslater.translatorservice.vocabulary.dto;

import com.just.AiAutomationTranslater.translatorservice.enums.Language;
import lombok.Data;

import java.util.HashSet;
import java.util.Set;

@Data
public class TermDTO {

    private Long id;
    private String termWord;
    private Language sourceLanguage;
    private Language targetLanguage;
    private Set<TermDefinitionDTO> termDefinitions = new HashSet<>();
    private Set<ExampleDTO> termExamples = new HashSet<>();
    private Set<ExampleDefinitionDTO> exampleDefinitions = new HashSet<>();
}
