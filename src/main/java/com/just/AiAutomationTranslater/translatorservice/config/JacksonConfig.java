package com.just.AiAutomationTranslater.translatorservice.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.Module;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.beans.factory.ObjectProvider;

@Configuration
public class JacksonConfig {

    @Bean
    @Primary
    public ObjectMapper objectMapper(ObjectProvider<Module> modules) {
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        modules.orderedStream().forEach(objectMapper::registerModule);
        return objectMapper;
    }
}
