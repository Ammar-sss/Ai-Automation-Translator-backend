package com.just.AiAutomationTranslater.translatorservice.translation.service;

import com.just.AiAutomationTranslater.translatorservice.ai.quota.AiQuotaService;
import com.just.AiAutomationTranslater.translatorservice.common.language.Language;
import com.just.AiAutomationTranslater.translatorservice.config.CacheConfig;
import com.just.AiAutomationTranslater.translatorservice.translation.ai.TranslationAiClient;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.AiResponse;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.TranslateRequest;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.TranslationResponse;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class TranslationServiceCachingTest {

    @Test
    void translate_simultaneousEquivalentTermsUseOneProviderCallAndQuotaCharge() throws Exception {
        AiQuotaService quotaService = mock(AiQuotaService.class);
        TranslationAiClient aiClient = mock(TranslationAiClient.class);
        AtomicInteger providerCalls = new AtomicInteger();
        CountDownLatch bothRequestsStarted = new CountDownLatch(2);
        CountDownLatch providerStarted = new CountDownLatch(1);
        CountDownLatch releaseProvider = new CountDownLatch(1);
        given(aiClient.translate(any(TranslateRequest.class))).willAnswer(invocation -> {
            providerCalls.incrementAndGet();
            providerStarted.countDown();
            if (!bothRequestsStarted.await(5, TimeUnit.SECONDS)
                    || !releaseProvider.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting to release the AI test response");
            }
            return AiResponse.builder().termDefinitions(List.of("bonjour")).build();
        });

        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.register(CacheConfig.class, TranslationResponseValidator.class, TranslationService.class);
            context.registerBean(AiQuotaService.class, () -> quotaService);
            context.registerBean(TranslationAiClient.class, () -> aiClient);
            context.refresh();

            TranslationService translationService = context.getBean(TranslationService.class);
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                Future<TranslationResponse> first = executor.submit(() -> translateAfterGate(
                        translationService, request(" hello "), ready, start, bothRequestsStarted));
                Future<TranslationResponse> second = executor.submit(() -> translateAfterGate(
                        translationService, request("hello"), ready, start, bothRequestsStarted));

                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                start.countDown();
                assertThat(providerStarted.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(bothRequestsStarted.await(5, TimeUnit.SECONDS)).isTrue();
                Thread.sleep(100);
                assertThat(providerCalls.get()).isEqualTo(1);
                releaseProvider.countDown();

                assertThat(first.get(5, TimeUnit.SECONDS).termWord()).isEqualTo("hello");
                assertThat(second.get(5, TimeUnit.SECONDS).termWord()).isEqualTo("hello");
                verify(aiClient, times(1)).translate(any(TranslateRequest.class));
                verify(quotaService, times(1)).consumeTranslationDailyQuota();
            } finally {
                releaseProvider.countDown();
                executor.shutdownNow();
            }
        }
    }

    private TranslationResponse translateAfterGate(
            TranslationService translationService,
            TranslateRequest request,
            CountDownLatch ready,
            CountDownLatch start,
            CountDownLatch bothRequestsStarted) throws InterruptedException {
        ready.countDown();
        start.await();
        bothRequestsStarted.countDown();
        return translationService.translate(request);
    }

    private TranslateRequest request(String term) {
        TranslateRequest request = new TranslateRequest();
        request.setTermWord(term);
        request.setSourceLanguage(Language.ENGLISH);
        request.setTargetLanguage(Language.FRENCH);
        return request;
    }
}