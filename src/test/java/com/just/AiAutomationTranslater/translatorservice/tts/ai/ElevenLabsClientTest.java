package com.just.AiAutomationTranslater.translatorservice.tts.ai;

import com.just.AiAutomationTranslater.translatorservice.exceptions.TtsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class ElevenLabsClientTest {

    private static final String BASE_URL = "https://elevenlabs.example.test/v1";

    private ElevenLabsClient elevenLabsClient;
    private MockRestServiceServer mockServer;

    @BeforeEach
    void setUp() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        elevenLabsClient = new ElevenLabsClient("test-api-key", BASE_URL, "test-model", messageSource);

        RestClient.Builder builder = RestClient.builder()
                .baseUrl(BASE_URL)
                .defaultHeader("xi-api-key", "test-api-key");
        mockServer = MockRestServiceServer.bindTo(builder).build();
        ReflectionTestUtils.setField(elevenLabsClient, "restClient", builder.build());
    }

    @Test
    void synthesize_sendsExpectedPayloadAndReturnsAudio() {
        byte[] expectedAudio = {1, 3, 5, 7};
        mockServer.expect(requestTo(BASE_URL + "/text-to-speech/voice123?output_format=mp3_44100_128"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("xi-api-key", "test-api-key"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                        {
                          "text": "hello",
                          "model_id": "test-model",
                          "voice_settings": {
                            "stability": 0.5,
                            "similarity_boost": 0.75
                          }
                        }
                        """))
                .andRespond(withSuccess(expectedAudio, MediaType.valueOf("audio/mpeg")));

        byte[] result = elevenLabsClient.synthesize("hello", "voice123");

        assertThat(result).containsExactly(expectedAudio);
        mockServer.verify();
    }

    @Test
    void synthesize_rejectsEmptyAudioResponse() {
        mockServer.expect(requestTo(BASE_URL + "/text-to-speech/voice123?output_format=mp3_44100_128"))
                .andRespond(withSuccess(new byte[0], MediaType.valueOf("audio/mpeg")));

        assertThatThrownBy(() -> elevenLabsClient.synthesize("hello", "voice123"))
                .isInstanceOf(TtsException.class)
                .hasMessage("Speech synthesis temporarily unavailable");

        mockServer.verify();
    }

    @Test
    void synthesize_wrapsProviderFailureWithoutExposingProviderDetails() {
        mockServer.expect(requestTo(BASE_URL + "/text-to-speech/voice123?output_format=mp3_44100_128"))
                .andRespond(withServerError());

        assertThatThrownBy(() -> elevenLabsClient.synthesize("hello", "voice123"))
                .isInstanceOf(TtsException.class)
                .hasMessage("Speech synthesis temporarily unavailable")
                .hasNoCause();

        mockServer.verify();
    }
}