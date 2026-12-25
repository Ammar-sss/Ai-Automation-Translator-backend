package com.just.AiAutomationTranslater.translatorservice.tts.dto;

import com.just.AiAutomationTranslater.translatorservice.common.language.Language;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class TtsRequest {
    @NotBlank(message = "{validation.tts.text.required}")
    @Size(max = 300, message = "{validation.tts.text.too.long}")
    private String text;

    @NotNull(message = "{validation.tts.language.required}")
    private Language language;

    // Optional: Flutter can override the default voice if needed
    @Pattern(regexp = "[A-Za-z0-9]{1,64}", message = "{validation.tts.voice.invalid}")
    private String voiceId;
}