package com.just.AiAutomationTranslater.translatorservice;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.RefreshToken;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.RefreshTokenRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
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

@SpringBootTest(properties = {
        "spring.data.redis.url=redis://localhost:6379",
        "app.verification.hmac-secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
})
@AutoConfigureMockMvc
class TranslatorserviceApplicationTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private RefreshTokenRepository refreshTokenRepository;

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
			Integer updated = new TransactionTemplate(transactionManager)
					.execute(status -> refreshTokenRepository.revokeIfActive(token, Instant.now(), replacement));
			return Objects.requireNonNull(updated);
		});
	}

}
