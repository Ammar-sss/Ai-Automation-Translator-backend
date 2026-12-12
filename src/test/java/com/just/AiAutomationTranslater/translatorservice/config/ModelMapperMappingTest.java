package com.just.AiAutomationTranslater.translatorservice.config;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.UserDTO;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.enums.Language;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.TermDTO;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.Example;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.ExampleDefinition;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.Term;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.TermDefinition;
import org.junit.jupiter.api.Test;
import org.modelmapper.ModelMapper;

import static org.assertj.core.api.Assertions.assertThat;

class ModelMapperMappingTest {

    private final ModelMapper modelMapper = new ModelMapperConfig().modelMapper();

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
        term.addExampleDefinition(ExampleDefinition.builder()
                .id(23L)
                .exampleDefinition("Bonjour.")
                .build());

        TermDTO result = modelMapper.map(term, TermDTO.class);

        assertThat(result.getId()).isEqualTo(12L);
        assertThat(result.getTermWord()).isEqualTo("hello");
        assertThat(result.getSourceLanguage()).isEqualTo(Language.ENGLISH);
        assertThat(result.getTargetLanguage()).isEqualTo(Language.FRENCH);
        assertThat(result.getTermDefinitions()).singleElement()
                .satisfies(definition -> {
                    assertThat(definition.getId()).isEqualTo(21L);
                    assertThat(definition.getDefinition()).isEqualTo("bonjour");
                });
        assertThat(result.getTermExamples()).singleElement()
                .satisfies(example -> assertThat(example.getExampleSentence()).isEqualTo("Hello there."));
        assertThat(result.getExampleDefinitions()).singleElement()
                .satisfies(definition -> assertThat(definition.getExampleDefinition()).isEqualTo("Bonjour."));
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
