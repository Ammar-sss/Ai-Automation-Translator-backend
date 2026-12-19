package com.just.AiAutomationTranslater.translatorservice.translation.ai;

import com.just.AiAutomationTranslater.translatorservice.enums.Language;
import com.just.AiAutomationTranslater.translatorservice.exceptions.TranslationAiException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnrecognizedTermException;
import com.just.AiAutomationTranslater.translatorservice.security.AiQuotaService;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.AiResponse;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.TranslateRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.core.io.Resource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Set;
import java.util.Locale;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class SpringAiTranslationClientTest {

    private final ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
    private final AiQuotaService aiQuotaService = mock(AiQuotaService.class);
    private final ResourceBundleMessageSource messageSource = messageSource();
    private final SpringAiTranslationClient translationClient =
            new SpringAiTranslationClient(chatClient, aiQuotaService, messageSource);

    private static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        return messageSource;
    }

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(translationClient, "promptTemplate", mock(Resource.class));
    }

    @Test
    void translate_returnsValidAiResponse() {
        AiResponse expected = AiResponse.builder()
                .termWord("hello")
                .termDefinitions(Set.of("bonjour"))
                .exampleSentence("Hello")
                .exampleDefinition("Bonjour")
                .build();
        givenAiResponse(expected);

        AiResponse result = translationClient.translate(request());

        assertThat(result).isSameAs(expected);
        verify(aiQuotaService).consumeTranslationDailyQuota();
        verify(aiQuotaService, never()).refundTranslationDailyQuota();
    }

    @Test
    void translate_rejectsNullResponse() {
        givenAiResponse(null);

        assertThatThrownBy(() -> translationClient.translate(request()))
                .isInstanceOf(TranslationAiException.class)
                .hasMessage("AI returned an empty or invalid response");
    }

    @Test
    void translate_rejectsResponseWithoutDefinitions() {
        givenAiResponse(AiResponse.builder().termWord("hello").termDefinitions(Set.of()).build());

        assertThatThrownBy(() -> translationClient.translate(request()))
                .isInstanceOf(TranslationAiException.class)
                .hasMessage("AI returned an empty or invalid response");
    }

    @Test
    void translate_rejectsResponseWithNullDefinitions() {
        givenAiResponse(AiResponse.builder().termWord("hello").build());

        assertThatThrownBy(() -> translationClient.translate(request()))
                .isInstanceOf(TranslationAiException.class)
                .hasMessage("AI returned an empty or invalid response");
    }

    @Test
    void translate_rejectsUnrecognizedTermIgnoringCaseAndWhitespace() {
        givenAiResponse(AiResponse.builder()
                .termDefinitions(Set.of("  unrecognized  "))
                .build());

        assertThatThrownBy(() -> translationClient.translate(request()))
                .isInstanceOf(UnrecognizedTermException.class)
                .hasMessage("The term could not be recognized");
        verify(aiQuotaService, never()).refundTranslationDailyQuota();
    }

    @Test
    void translate_wrapsProviderFailureWithSafeMessage() {
        given(chatClient.prompt()
                .user(org.mockito.ArgumentMatchers.<Consumer<ChatClient.PromptUserSpec>>any())
                .call()
                .entity(AiResponse.class))
                .willThrow(new IllegalStateException("provider credentials leaked"));

        assertThatThrownBy(() -> translationClient.translate(request()))
                .isInstanceOf(TranslationAiException.class)
                .hasMessage("Translation temporarily unavailable")
                .hasNoCause();
        verify(aiQuotaService).refundTranslationDailyQuota();
    }

    @Test
    void translate_localizesUnavailableMessageUsingRequestLocale() {
        given(chatClient.prompt()
                .user(org.mockito.ArgumentMatchers.<Consumer<ChatClient.PromptUserSpec>>any())
                .call()
                .entity(AiResponse.class))
                .willThrow(new IllegalStateException("provider failure"));
        LocaleContextHolder.setLocale(Locale.forLanguageTag("ar"));

        try {
            assertThatThrownBy(() -> translationClient.translate(request()))
                    .isInstanceOf(TranslationAiException.class)
                    .hasMessage("الترجمة غير متاحة مؤقتًا");
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }

    private void givenAiResponse(AiResponse response) {
        given(chatClient.prompt()
                .user(org.mockito.ArgumentMatchers.<Consumer<ChatClient.PromptUserSpec>>any())
                .call()
                .entity(AiResponse.class))
                .willReturn(response);
    }

    private TranslateRequest request() {
        TranslateRequest request = new TranslateRequest();
        request.setTermWord("hello");
        request.setSourceLanguage(Language.ENGLISH);
        request.setTargetLanguage(Language.FRENCH);
        return request;
    }
}