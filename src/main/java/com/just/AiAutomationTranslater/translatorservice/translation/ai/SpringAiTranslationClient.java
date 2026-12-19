package com.just.AiAutomationTranslater.translatorservice.translation.ai;

import com.just.AiAutomationTranslater.translatorservice.exceptions.TranslationAiException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnrecognizedTermException;
import com.just.AiAutomationTranslater.translatorservice.security.AiQuotaService;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.AiResponse;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.TranslateRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class SpringAiTranslationClient implements TranslationAiClient {

    private final ChatClient chatClient;
    private final AiQuotaService aiQuotaService;
    private final MessageSource messageSource;

    @Value("classpath:/prompts/translate-term.st")
    private Resource promptTemplate;

    private static final String UNRECOGNIZED = "UNRECOGNIZED";

    @Override
    @Cacheable(cacheNames = "translations",
            sync = true,
            key = "#r.termWord + ':' + #r.sourceLanguage + ':' + #r.targetLanguage")
    public AiResponse translate(TranslateRequest r) {
        aiQuotaService.consumeTranslationDailyQuota();
        AiResponse response;
        try {
            response = chatClient.prompt()
                    .user(u -> u.text(promptTemplate)
                            .param("term", r.getTermWord())
                            .param("source", r.getSourceLanguage().name())
                            .param("target", r.getTargetLanguage().name()))
                    .call()
                    .entity(AiResponse.class);

            if (response == null || response.getTermDefinitions() == null
                    || response.getTermDefinitions().isEmpty()) {
                throw new TranslationAiException(message("translation.ai.invalid.response"));
            }

        } catch (TranslationAiException e) {
            aiQuotaService.refundTranslationDailyQuota();
            throw e;
        } catch (Exception e) {
            aiQuotaService.refundTranslationDailyQuota();
            log.error("AI translation failed ({} -> {})",
                    r.getSourceLanguage(), r.getTargetLanguage(), e);
            throw new TranslationAiException(message("translation.ai.unavailable"));
        }

        if (response.getTermDefinitions().stream()
                .anyMatch(d -> d != null && UNRECOGNIZED.equalsIgnoreCase(d.trim()))) {
            throw new UnrecognizedTermException(message("translation.term.unrecognized"));
        }
        return response;
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }
}