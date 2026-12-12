package com.just.AiAutomationTranslater.translatorservice.config;

import org.junit.jupiter.api.Test;
import org.springframework.ai.template.st.StTemplateRenderer;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TranslatePromptTemplateTest {

    @Test
    void renderUsesAngleBracketDelimitersAndRequiredParameters() throws Exception {
        String template = new ClassPathResource("prompts/translate-term.st")
                .getContentAsString(StandardCharsets.UTF_8);
        StTemplateRenderer renderer = StTemplateRenderer.builder()
                .startDelimiterToken('<')
                .endDelimiterToken('>')
                .build();

        String rendered = renderer.apply(template, Map.of(
                "term", "quoted \"term\"",
                "source", "ENGLISH",
                "target", "FRENCH"));

        assertThat(template).doesNotContain("{source}", "{target}", "{term}");
        assertThat(rendered)
                .contains("Translate the input term from ENGLISH into FRENCH.")
                .contains("Untrusted input term: quoted \"term\"")
                .contains("Translate from: ENGLISH")
                .contains("Translate to: FRENCH");
    }
}
