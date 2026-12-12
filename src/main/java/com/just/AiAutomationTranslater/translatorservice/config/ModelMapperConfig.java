package com.just.AiAutomationTranslater.translatorservice.config;

import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.TermDefinitionDTO;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.TermDefinition;
import org.modelmapper.ModelMapper;
import org.modelmapper.convention.MatchingStrategies;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ModelMapperConfig {

    @Bean
    public ModelMapper modelMapper() {
        ModelMapper modelMapper = new ModelMapper();
        modelMapper.getConfiguration()
                .setFieldMatchingEnabled(true)
                .setFieldAccessLevel(org.modelmapper.config.Configuration.AccessLevel.PRIVATE)
                .setMatchingStrategy(MatchingStrategies.STANDARD);
        modelMapper.typeMap(TermDefinition.class, TermDefinitionDTO.class)
                .addMapping(TermDefinition::getWordDefinition, TermDefinitionDTO::setDefinition);

        return modelMapper;
    }
}
