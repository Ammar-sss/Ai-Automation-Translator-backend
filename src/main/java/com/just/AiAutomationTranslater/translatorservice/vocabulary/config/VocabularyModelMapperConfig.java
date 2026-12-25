package com.just.AiAutomationTranslater.translatorservice.vocabulary.config;

import com.just.AiAutomationTranslater.translatorservice.common.mapper.ModelMapperConfigurer;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.TermDefinitionDTO;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.TermDefinition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class VocabularyModelMapperConfig {

    @Bean
    public ModelMapperConfigurer vocabularyModelMapperConfigurer() {
        return modelMapper -> modelMapper.typeMap(TermDefinition.class, TermDefinitionDTO.class)
                .setConverter(context -> new TermDefinitionDTO(
                        context.getSource().getId(), context.getSource().getWordDefinition()));
    }
}