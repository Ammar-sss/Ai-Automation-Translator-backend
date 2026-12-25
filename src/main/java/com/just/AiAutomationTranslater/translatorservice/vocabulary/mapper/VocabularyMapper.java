package com.just.AiAutomationTranslater.translatorservice.vocabulary.mapper;

import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.ExampleDTO;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.ExampleTranslationDTO;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.TermDTO;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.TermDefinitionDTO;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.Term;
import org.springframework.stereotype.Component;

import java.util.stream.Collectors;

@Component
public class VocabularyMapper {

    public TermDTO toDto(Term term) {
        return new TermDTO(
                term.getId(),
                term.getTermWord(),
                term.getSourceLanguage(),
                term.getTargetLanguage(),
                term.getTermDefinitions().stream()
                        .map(definition -> new TermDefinitionDTO(definition.getId(), definition.getWordDefinition()))
                        .collect(Collectors.toSet()),
                term.getTermExamples().stream()
                        .map(example -> new ExampleDTO(example.getId(), example.getExampleSentence()))
                        .collect(Collectors.toSet()),
                term.getExampleTranslations().stream()
                        .map(translation -> new ExampleTranslationDTO(
                                translation.getId(), translation.getExampleTranslation()))
                        .collect(Collectors.toSet()));
    }
}