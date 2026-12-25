package com.just.AiAutomationTranslater.translatorservice;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.RefreshToken;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.RefreshTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.common.language.Language;
import com.just.AiAutomationTranslater.translatorservice.security.ratelimit.RedisRateLimiter;
import com.just.AiAutomationTranslater.translatorservice.tts.ai.TtsAiClient;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.Example;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.ExampleTranslation;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.Term;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.TermDefinition;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.repository.TermRepository;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TranslatorserviceApplicationTests {

	@MockitoBean
	private ChatClient chatClient;

	@MockitoBean
	private TtsAiClient ttsAiClient;

	@MockitoBean
	private StringRedisTemplate redisTemplate;

	@MockitoBean
	private JavaMailSender mailSender;

	@MockitoBean
	private RedisRateLimiter redisRateLimiter;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private RefreshTokenRepository refreshTokenRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private TermRepository termRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Test
	void contextLoads() {
	}

	@Test
	void adminEndpointRejectsUnauthenticatedRequests() throws Exception {
		mockMvc.perform(get("/api/v1/admin/all"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.statusCode").value(401));
	}

	@Test
	void concurrentRefreshRotationAllowsOnlyOneUpdate() throws Exception {
		String token = "integration-token-" + java.util.UUID.randomUUID();
		RefreshToken storedToken = refreshTokenRepository.saveAndFlush(RefreshToken.builder()
				.token(token)
				.userEmail("integration@example.com")
				.expiryDate(Instant.now().plusSeconds(600))
				.build());

		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
			Future<Integer> first = submitRotation(executor, ready, start, token, "replacement-a");
			Future<Integer> second = submitRotation(executor, ready, start, token, "replacement-b");

			assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
			start.countDown();

			assertThat(first.get(10, TimeUnit.SECONDS) + second.get(10, TimeUnit.SECONDS)).isEqualTo(1);
			RefreshToken rotated = refreshTokenRepository.findByToken(token).orElseThrow();
			assertThat(rotated.isRevoked()).isTrue();
			assertThat(rotated.getReplacedByToken()).isIn("replacement-a", "replacement-b");
		} finally {
			refreshTokenRepository.deleteById(storedToken.getId());
		}
	}

	@Test
	@Transactional
	void conditionalUserStateUpdatesAreAtomicAndPreserveAccountState() {
		User user = userRepository.saveAndFlush(User.builder()
				.username("state-update-test")
				.email("state-update-" + java.util.UUID.randomUUID() + "@example.com")
				.password("not-used")
				.enabled(true)
				.emailVerified(true)
				.failedAttempts(3)
				.lockUntil(Instant.now().plusSeconds(60))
				.build());

		assertThat(userRepository.disableIfEnabled(user.getId())).isEqualTo(1);
		assertThat(userRepository.disableIfEnabled(user.getId())).isZero();
		assertThat(userRepository.enableIfDisabled(user.getId())).isEqualTo(1);
		assertThat(userRepository.enableIfDisabled(user.getId())).isZero();

		Instant loginTime = Instant.now().truncatedTo(ChronoUnit.MICROS);
		assertThat(userRepository.recordSuccessfulLogin(user.getId(), loginTime)).isEqualTo(1);

		User updatedUser = userRepository.findById(user.getId()).orElseThrow();
		assertThat(updatedUser.isEnabled()).isTrue();
		assertThat(updatedUser.getFailedAttempts()).isZero();
		assertThat(updatedUser.getLockUntil()).isNull();
		assertThat(updatedUser.getLastLoginAttempt()).isEqualTo(loginTime);
	}

	@Test
	@Transactional
	void vocabularyDetailLoadsChildrenAndOwnedDeleteUsesDatabaseCascades() {
		User user = userRepository.saveAndFlush(User.builder()
				.username("vocab-perf-test")
				.email("vocab-perf-" + java.util.UUID.randomUUID() + "@example.com")
				.password("not-used")
				.enabled(true)
				.emailVerified(true)
				.build());
		Term term = Term.builder()
				.termWord("performance-test")
				.sourceLanguage(Language.ENGLISH)
				.targetLanguage(Language.FRENCH)
				.userId(user.getId())
				.build();
		term.addTermDefinition(TermDefinition.builder().wordDefinition("definition").build());
		term.addTermExample(Example.builder().exampleSentence("example").build());
		term.addExampleTranslation(ExampleTranslation.builder().exampleTranslation("example translation").build());
		Term saved = termRepository.saveAndFlush(term);

		Term loaded = termRepository.findByIdAndUserId(saved.getId(), user.getId()).orElseThrow();
		assertThat(Hibernate.isInitialized(loaded.getTermDefinitions())).isTrue();
		assertThat(Hibernate.isInitialized(loaded.getTermExamples())).isTrue();
		assertThat(Hibernate.isInitialized(loaded.getExampleTranslations())).isTrue();
		assertThat(loaded.getTermDefinitions()).hasSize(1);
		assertThat(loaded.getTermExamples()).hasSize(1);
		assertThat(loaded.getExampleTranslations()).hasSize(1);

		assertThat(termRepository.deleteOwned(saved.getId(), user.getId())).isEqualTo(1);
		assertThat(jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM term_definitions WHERE term_id = ?", Integer.class, saved.getId()))
				.isZero();
		assertThat(jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM examples WHERE term_id = ?", Integer.class, saved.getId()))
				.isZero();
		assertThat(jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM example_translations WHERE term_id = ?", Integer.class, saved.getId()))
				.isZero();
	}

	private Future<Integer> submitRotation(
			ExecutorService executor,
			CountDownLatch ready,
			CountDownLatch start,
			String token,
			String replacement) {
		return executor.submit(() -> {
			ready.countDown();
			if (!start.await(5, TimeUnit.SECONDS)) {
				throw new IllegalStateException("Timed out waiting to start token rotation");
			}
			Integer updated = new TransactionTemplate(transactionManager).execute(_ -> refreshTokenRepository.revokeIfActive(token, Instant.now(), replacement));
			return Objects.requireNonNull(updated);
		});
	}

}
