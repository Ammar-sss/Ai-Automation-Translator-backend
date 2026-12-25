package com.just.AiAutomationTranslater.translatorservice.translation.dto;

import com.just.AiAutomationTranslater.translatorservice.common.language.Language;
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

    @NotBlank(message = "{validation.translation.term.required}")
    @Size(max = 255, message = "{validation.translation.term.too.long}")
    @Pattern(regexp = "[^\\p{Cc}\\p{Zl}\\p{Zp}]*", message = "{validation.translation.term.control.characters}")
    private String termWord;

    @NotNull(message = "{validation.source.language.required}")
    private Language sourceLanguage;

    @NotNull(message = "{validation.target.language.required}")
    private Language targetLanguage;
}
