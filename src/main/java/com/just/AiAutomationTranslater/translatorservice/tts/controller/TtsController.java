package com.just.AiAutomationTranslater.translatorservice.tts.controller;

import com.just.AiAutomationTranslater.translatorservice.tts.dto.TtsRequest;
import com.just.AiAutomationTranslater.translatorservice.tts.service.TtsService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/tts")
public class TtsController {

    private final TtsService ttsService;

    // POST endpoint (standard JSON body)
    @PostMapping(value = {"/synthesize", "/stream"}, produces = "audio/mpeg")
    public ResponseEntity<byte[]> synthesize(@Valid @RequestBody TtsRequest request) {
        byte[] audioData = ttsService.generateSpeech(request);

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"speech.mp3\"")
                .contentType(MediaType.valueOf("audio/mpeg"))
                .body(audioData);
    }
}