package com.just.AiAutomationTranslater.translatorservice.tts.ai;

import com.fasterxml.jackson.annotation.JsonProperty;

public record ElevenLabsPayload(
        String text,
        @JsonProperty("model_id") String modelId,
        @JsonProperty("voice_settings") VoiceSettings voiceSettings) {

    public record VoiceSettings(
            Double stability,
            @JsonProperty("similarity_boost") Double similarityBoost) {
    }
}