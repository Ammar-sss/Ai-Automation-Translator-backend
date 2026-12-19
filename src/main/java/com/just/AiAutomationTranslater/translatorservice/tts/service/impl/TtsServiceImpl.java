package com.just.AiAutomationTranslater.translatorservice.tts.service.impl;

import com.just.AiAutomationTranslater.translatorservice.exceptions.BadRequestException;
import com.just.AiAutomationTranslater.translatorservice.security.AiQuotaService;
import com.just.AiAutomationTranslater.translatorservice.tts.ai.TtsAiClient;
import com.just.AiAutomationTranslater.translatorservice.tts.dto.TtsRequest;
import com.just.AiAutomationTranslater.translatorservice.tts.service.TtsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;

import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j

public class TtsServiceImpl implements TtsService {

    private final TtsAiClient ttsAiClient;
    private final AiQuotaService aiQuotaService;
    private final MessageSource messageSource;

    @Value("${elevenlabs.voice-id:JBFqnCBsd6RMkjVDRZzb}")
    private String defaultVoiceId;

    @Value("${elevenlabs.allowed-voice-ids:}")
    private Set<String> allowedVoiceIds;

    @Override
    @Cacheable(
            cacheNames = "tts",
            key = "#request.language.name() + ':' + (#request.voiceId ?: 'default') + ':' + #request.text.trim().toLowerCase()"
    )
    public byte[] generateSpeech(TtsRequest request) {
        String voiceId = (request.getVoiceId() != null && !request.getVoiceId().isBlank())
                ? request.getVoiceId()
                : defaultVoiceId;

        if (!voiceId.equals(defaultVoiceId) && !allowedVoiceIds.contains(voiceId)) {
            throw new BadRequestException(message("tts.voice.not.allowed"));
        }

        log.info("Generating TTS for language [{}] using voice [{}]", request.getLanguage(), voiceId);
        aiQuotaService.consumeTtsDailyQuota();
        try {
            return ttsAiClient.synthesize(request.getText().trim(), voiceId);
        } catch (RuntimeException e) {
            aiQuotaService.refundTtsDailyQuota();
            throw e;
        }
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }
}
