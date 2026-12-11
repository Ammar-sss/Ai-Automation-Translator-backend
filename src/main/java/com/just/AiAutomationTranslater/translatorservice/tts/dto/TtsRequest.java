package com.just.AiAutomationTranslater.translatorservice.tts.dto;

import com.just.AiAutomationTranslater.translatorservice.enums.Language;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class TtsRequest {
    @NotBlank(message = "Text is required")
    @Size(max = 1000, message = "Text exceeds maximum character limit")
    private String text;

    @NotNull(message = "Language is required")
    private Language language;

    // Optional: Flutter can override the default voice if needed
    @Pattern(regexp = "[A-Za-z0-9]{1,64}", message = "Invalid voice id")
    private String voiceId;
}