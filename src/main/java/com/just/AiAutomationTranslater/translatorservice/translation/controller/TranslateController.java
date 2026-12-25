package com.just.AiAutomationTranslater.translatorservice.translation.controller;

import com.just.AiAutomationTranslater.translatorservice.common.web.ApiPaths;
import com.just.AiAutomationTranslater.translatorservice.common.web.Response;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.TranslateRequest;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.TranslationResponse;
import com.just.AiAutomationTranslater.translatorservice.translation.service.TranslationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping(ApiPaths.TRANSLATE)
public class TranslateController {

    private final TranslationService translationService;
    private final MessageSource messageSource;

    @PostMapping
    ResponseEntity<Response<TranslationResponse>> translate(@Valid @RequestBody TranslateRequest request) {
        TranslationResponse result = translationService.translate(request);
        return ResponseEntity.ok(Response.ok(result,
                messageSource.getMessage("translation.success", null, LocaleContextHolder.getLocale())));
    }
}
