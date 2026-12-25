package com.just.AiAutomationTranslater.translatorservice.common.mapper;

import org.modelmapper.ModelMapper;

@FunctionalInterface
public interface ModelMapperConfigurer {

    void configure(ModelMapper modelMapper);
}