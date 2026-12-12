package com.just.AiAutomationTranslater.translatorservice.translation.dto;

import com.just.AiAutomationTranslater.translatorservice.enums.Language;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/*
Flutter to spring
**/
@Data
public class TranslateRequest {

    @NotBlank(message = "term is required")
    @Size(max = 255, message = "term must be at most 255 characters")
    @Pattern(regexp = "[^\\p{Cc}\\p{Zl}\\p{Zp}]*", message = "term must not contain control characters or line separators")
    private String termWord;

    @NotNull(message = "source language is required")
    private Language sourceLanguage;

    @NotNull(message = "target language is required")
    private Language targetLanguage;
}
