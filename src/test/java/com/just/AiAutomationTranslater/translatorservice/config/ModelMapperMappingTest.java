package com.just.AiAutomationTranslater.translatorservice.config;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.common.language.Language;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.TermDTO;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.Example;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.ExampleTranslation;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.Term;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.TermDefinition;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.mapper.VocabularyMapper;
import org.junit.jupiter.api.Test;
import org.modelmapper.ModelMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ModelMapperMappingTest {

    private final ModelMapper modelMapper = new ModelMapperConfig().modelMapper(List.of());

    @Test
    void mapsTermAndNestedVocabularyFieldsToDto() {
        Term term = Term.builder()
                .id(12L)
                .termWord("hello")
                .sourceLanguage(Language.ENGLISH)
                .targetLanguage(Language.FRENCH)
                .build();
        term.addTermDefinition(TermDefinition.builder()
                .id(21L)
                .wordDefinition("bonjour")
                .build());
        term.addTermExample(Example.builder()
                .id(22L)
                .exampleSentence("Hello there.")
                .build());
        term.addExampleTranslation(ExampleTranslation.builder()
                .id(23L)
                .exampleTranslation("Bonjour.")
                .build());

        TermDTO result = new VocabularyMapper().toDto(term);

        assertThat(result.id()).isEqualTo(12L);
        assertThat(result.termWord()).isEqualTo("hello");
        assertThat(result.sourceLanguage()).isEqualTo(Language.ENGLISH);
        assertThat(result.targetLanguage()).isEqualTo(Language.FRENCH);
        assertThat(result.termDefinitions()).singleElement()
                .satisfies(definition -> {
                    assertThat(definition.id()).isEqualTo(21L);
                    assertThat(definition.definition()).isEqualTo("bonjour");
                });
        assertThat(result.termExamples()).singleElement()
                .satisfies(example -> assertThat(example.exampleSentence()).isEqualTo("Hello there."));
        assertThat(result.exampleTranslations()).singleElement()
                .satisfies(translation -> assertThat(translation.exampleTranslation()).isEqualTo("Bonjour."));
    }

    @Test
    void mapsUserProfileFieldsWithoutExposingPassword() {
        User user = User.builder()
                .id(31L)
                .username("translator")
                .email("translator@example.com")
                .password("not-for-response")
                .enabled(true)
                .build();

        UserDTO result = modelMapper.map(user, UserDTO.class);

        assertThat(result.getId()).isEqualTo(31L);
        assertThat(result.getUsername()).isEqualTo("translator");
        assertThat(result.getEmail()).isEqualTo("translator@example.com");
        assertThat(result.isEnabled()).isTrue();
    }
}
