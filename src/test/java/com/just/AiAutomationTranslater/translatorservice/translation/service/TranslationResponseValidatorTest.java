package com.just.AiAutomationTranslater.translatorservice.translation.service;

import com.just.AiAutomationTranslater.translatorservice.exceptions.TranslationAiException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnrecognizedTermException;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.AiResponse;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.TranslationResponse;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TranslationResponseValidatorTest {

    private final TranslationResponseValidator validator = new TranslationResponseValidator();

    @Test
    void toPublicResponse_usesRequestedTermAndMapsProviderContent() {
        AiResponse aiResponse = AiResponse.builder()
                .termWord("provider returned different spelling")
                .termDefinitions(List.of("premier sens", "deuxième sens"))
                .exampleSentence("Hello")
                .exampleDefinition("Bonjour")
                .build();

        TranslationResponse result = validator.toPublicResponse(aiResponse, "hello");

        assertThat(result.termWord()).isEqualTo("hello");
        assertThat(result.termDefinitions()).containsExactly("premier sens", "deuxième sens");
        assertThat(result.exampleSentence()).isEqualTo("Hello");
        assertThat(result.exampleDefinition()).isEqualTo("Bonjour");
    }

    @Test
    void toPublicResponse_rejectsMissingOrInvalidDefinitionsAndOversizedContent() {
        List<String> tooManyDefinitions = IntStream.range(0, 11)
                .mapToObj(i -> "definition " + i)
                .toList();
        List<String> nullDefinition = Arrays.asList((String) null);

        assertInvalid(null);
        assertInvalid(AiResponse.builder().build());
        assertInvalid(AiResponse.builder().termDefinitions(List.of()).build());
        assertInvalid(AiResponse.builder().termDefinitions(tooManyDefinitions).build());
        assertInvalid(AiResponse.builder().termDefinitions(nullDefinition).build());
        assertInvalid(AiResponse.builder().termDefinitions(List.of(" ")).build());
        assertInvalid(AiResponse.builder().termDefinitions(List.of("x".repeat(256))).build());
        assertInvalid(AiResponse.builder()
                .termDefinitions(List.of("bonjour"))
                .exampleSentence("x".repeat(256))
                .build());
        assertInvalid(AiResponse.builder()
                .termDefinitions(List.of("bonjour"))
                .exampleDefinition("x".repeat(256))
                .build());
    }

    @Test
    void toPublicResponse_throwsUnrecognizedTermExceptionIgnoringCaseAndWhitespace() {
        AiResponse aiResponse = AiResponse.builder()
                .termDefinitions(List.of("  unrecognized  "))
                .build();

        assertThatThrownBy(() -> validator.toPublicResponse(aiResponse, "hello"))
                .isInstanceOf(UnrecognizedTermException.class)
                .hasMessage("translation.term.unrecognized");
    }

    private void assertInvalid(AiResponse response) {
        assertThatThrownBy(() -> validator.toPublicResponse(response, "hello"))
                .isInstanceOf(TranslationAiException.class)
                .hasMessage("translation.ai.invalid.response");
    }
}