package com.just.AiAutomationTranslater.translatorservice.persistence;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.common.language.Language;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.Term;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.repository.TermRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "spring.datasource.url=${DB_URL}",
        "spring.datasource.username=${DB_USERNAME}",
        "spring.datasource.password=${DB_PASSWORD}",
        "spring.datasource.driver-class-name=org.postgresql.Driver",
        "spring.flyway.url=${DB_URL}",
        "spring.flyway.user=${DB_USERNAME}",
        "spring.flyway.password=${DB_PASSWORD}",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "POSTGRES_MIGRATION_TEST", matches = "true")
@DisplayName("PostgreSQL Flyway compatibility")
class FlywayPostgresCompatibilityTest {

    @Autowired
    private Flyway flyway;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TermRepository termRepository;

    @Test
    @DisplayName("All migrations apply and the Hibernate model validates against PostgreSQL")
    void allMigrationsApplyAndValidateSchema() {
        assertThat(flyway.info().current()).isNotNull();
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("12");
    }

    @Test
    @DisplayName("Normalized vocabulary index rejects case and surrounding-space variants")
    void normalizedVocabularyIndexRejectsEquivalentKeys() {
        User user = userRepository.saveAndFlush(User.builder()
                .username("normalized-index-test")
                .email("normalized-index-" + UUID.randomUUID() + "@example.invalid")
                .password("test-password")
                .enabled(true)
                .emailVerified(true)
                .build());

        try {
            termRepository.saveAndFlush(term(user.getId(), "Hello"));

            assertThatThrownBy(() -> termRepository.saveAndFlush(term(user.getId(), "  HELLO  ")))
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            userRepository.deleteById(user.getId());
        }
    }

    private static Term term(Long userId, String termWord) {
        return Term.builder()
                .termWord(termWord)
                .userId(userId)
                .sourceLanguage(Language.ENGLISH)
                .targetLanguage(Language.FRENCH)
                .build();
    }
}
