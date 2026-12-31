package com.just.AiAutomationTranslater.translatorservice.persistence;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.notification.email.entity.EmailOutboxMessage;
import com.just.AiAutomationTranslater.translatorservice.notification.email.repository.EmailOutboxRepository;
import com.just.AiAutomationTranslater.translatorservice.notification.email.service.EmailCodeCipher;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.entity.Role;
import com.just.AiAutomationTranslater.translatorservice.authuser.role.repository.RoleRepository;
import com.just.AiAutomationTranslater.translatorservice.ai.quota.AiQuotaService;
import com.just.AiAutomationTranslater.translatorservice.translation.dto.AiResponse;
import com.just.AiAutomationTranslater.translatorservice.tts.ai.TtsAiClient;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:api-lifecycle-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DisplayName("API account and protected-resource lifecycle")
class ApiLifecycleIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private EmailOutboxRepository emailOutboxRepository;

    @Autowired
    private EmailCodeCipher emailCodeCipher;

    @MockitoBean(answers = Answers.RETURNS_DEEP_STUBS)
    private ChatClient chatClient;

    @MockitoBean
    private TtsAiClient ttsAiClient;

    @MockitoBean
    private AiQuotaService aiQuotaService;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    @MockitoBean
    private JavaMailSender mailSender;

    @Test
    @DisplayName("Registration, login, protected calls, refresh, logout, and revoked-token rejection work end to end")
    void accountLifecycleUsesOnlyStubbedExternalClients() throws Exception {
        given(redisTemplate.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .willReturn(List.of(1L, 100L, 0L));
        given(mailSender.createMimeMessage())
                .willAnswer(invocation -> new MimeMessage(Session.getInstance(new Properties())));
        doNothing().when(mailSender).send(any(MimeMessage.class));

        AiResponse translated = AiResponse.builder()
                .termWord("hello")
                .termDefinitions(List.of("bonjour"))
                .exampleSentence("Hello there")
                .exampleDefinition("Bonjour")
                .build();
        given(chatClient.prompt()
                .user(org.mockito.ArgumentMatchers.<Consumer<ChatClient.PromptUserSpec>>any())
                .call()
                .entity(AiResponse.class))
                .willReturn(translated);
        clearInvocations(chatClient);

        roleRepository.saveAndFlush(Role.builder().roleName("USER").build());
        String email = "flow-" + UUID.randomUUID() + "@example.invalid";
        MvcResult registration = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of(
                                "username", "flow-user",
                                "email", email,
                                "password", "StrongPass1!"))))
                .andReturn();
        assertThat(registration.getResponse().getStatus()).isEqualTo(202);
        assertThat(json(registration).path("statusCode").asInt()).isEqualTo(202);
        assertThat(userRepository.findByEmail(email)).isEmpty();

        MvcResult earlyLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of(
                                "email", email,
                                "password", "StrongPass1!"))))
                .andReturn();
        assertThat(earlyLogin.getResponse().getStatus()).isEqualTo(401);

        EmailOutboxMessage verificationMessage = emailOutboxRepository.findAll().stream()
                .filter(message -> email.equals(message.getRecipientEmail()))
                .findFirst()
                .orElseThrow();
        String verificationCode = emailCodeCipher.decrypt(verificationMessage.getEncryptedCode());
        MvcResult verification = mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of(
                                "email", email,
                                "code", verificationCode))))
                .andReturn();
        assertThat(verification.getResponse().getStatus()).isEqualTo(200);

        User registeredUser = userRepository.findByEmail(email).orElseThrow();
        assertThat(registeredUser.isEmailVerified()).isTrue();

        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of(
                                "email", email,
                                "password", "StrongPass1!"))))
                .andReturn();
        assertThat(login.getResponse().getStatus()).isEqualTo(200);
        String accessToken = json(login).path("data").path("token").asText();
        String refreshToken = json(login).path("data").path("refreshToken").asText();
        assertThat(accessToken).isNotBlank();
        assertThat(refreshToken).isNotBlank();

        MvcResult vocabulary = mockMvc.perform(get("/api/v1/vocabulary")
                        .header("Authorization", "Bearer " + accessToken))
                .andReturn();
        assertThat(vocabulary.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(vocabulary).path("statusCode").asInt()).isEqualTo(200);

        MvcResult savedTerm = mockMvc.perform(post("/api/v1/vocabulary")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"termWord":"integration-term","sourceLanguage":"ENGLISH",
                                 "targetLanguage":"FRENCH","termDefinitions":["definition"]}
                                """))
                .andReturn();
        assertThat(savedTerm.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(savedTerm).path("data").path("termWord").asText()).isEqualTo("integration-term");

        String translationPayload = """
                {"termWord":"hello","sourceLanguage":"ENGLISH","targetLanguage":"FRENCH"}
                """;
        MvcResult firstTranslation = mockMvc.perform(post("/api/v1/translate")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(translationPayload))
                .andReturn();
        MvcResult cachedTranslation = mockMvc.perform(post("/api/v1/translate")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(translationPayload))
                .andReturn();
        assertThat(firstTranslation.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(firstTranslation).path("data").path("termWord").asText()).isEqualTo("hello");
        assertThat(cachedTranslation.getResponse().getStatus()).isEqualTo(200);
        verify(chatClient, times(1)).prompt();
        verify(aiQuotaService, times(1)).consumeTranslationDailyQuota();

        byte[] expectedAudio = {1, 2, 3, 4};
        given(ttsAiClient.synthesize("Hello", "testVoice123")).willReturn(expectedAudio);
        String ttsPayload = """
                {"text":"Hello","language":"ENGLISH"}
                """;
        MvcResult firstSpeech = mockMvc.perform(post("/api/v1/tts/synthesize")
                        .header("Authorization", "Bearer " + accessToken)
                        .accept(MediaType.valueOf("audio/mpeg"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ttsPayload))
                .andReturn();
        MvcResult cachedSpeech = mockMvc.perform(post("/api/v1/tts/synthesize")
                        .header("Authorization", "Bearer " + accessToken)
                        .accept(MediaType.valueOf("audio/mpeg"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"text":" Hello ","language":"ENGLISH"}
                                """))
                .andReturn();
        assertThat(firstSpeech.getResponse().getStatus()).isEqualTo(200);
        assertThat(firstSpeech.getResponse().getContentType()).startsWith("audio/mpeg");
        assertThat(firstSpeech.getResponse().getContentAsByteArray()).containsExactly(expectedAudio);
        assertThat(cachedSpeech.getResponse().getContentAsByteArray()).containsExactly(expectedAudio);
        verify(ttsAiClient, times(1)).synthesize("Hello", "testVoice123");
        verify(aiQuotaService, times(1)).consumeTtsDailyQuota();

        MvcResult refresh = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("refreshToken", refreshToken))))
                .andReturn();
        assertThat(refresh.getResponse().getStatus()).isEqualTo(200);
        String rotatedRefreshToken = json(refresh).path("data").path("refreshToken").asText();
        assertThat(rotatedRefreshToken).isNotBlank().isNotEqualTo(refreshToken);

        MvcResult logout = mockMvc.perform(post("/api/v1/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of(
                                "refreshToken", rotatedRefreshToken))))
                .andReturn();
        assertThat(logout.getResponse().getStatus()).isEqualTo(200);

        MvcResult rejectedRefresh = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of(
                                "refreshToken", rotatedRefreshToken))))
                .andReturn();
        assertThat(rejectedRefresh.getResponse().getStatus()).isEqualTo(401);
        assertThat(json(rejectedRefresh).path("statusCode").asInt()).isEqualTo(401);
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsByteArray());
    }
}