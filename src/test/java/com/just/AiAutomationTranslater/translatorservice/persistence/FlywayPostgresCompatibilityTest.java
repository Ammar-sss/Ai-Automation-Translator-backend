package com.just.AiAutomationTranslater.translatorservice.persistence;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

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

    @Test
    @DisplayName("All migrations apply and the Hibernate model validates against PostgreSQL")
    void allMigrationsApplyAndValidateSchema() {
        assertThat(flyway.info().current()).isNotNull();
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("8");
    }
}
