package com.just.AiAutomationTranslater.translatorservice.persistence;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.RefreshToken;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.UserIdentity;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.PendingRegistration;
import com.just.AiAutomationTranslater.translatorservice.authuser.entity.VerificationToken;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.RefreshTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.PendingRegistrationRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserIdentityRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.VerificationTokenRepository;
import com.just.AiAutomationTranslater.translatorservice.common.language.Language;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.Term;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.repository.TermRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:repository-jpa-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@ActiveProfiles("test")
@DisplayName("Repository persistence contracts")
class RepositoryJpaTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserIdentityRepository userIdentityRepository;

    @Autowired
    private PendingRegistrationRepository pendingRegistrationRepository;

    @Autowired
    private VerificationTokenRepository verificationTokenRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private TermRepository termRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName("Vocabulary repository filters by owner and returns descending pages")
    void vocabularyQueriesAreOwnerScopedAndPageable() {
        User owner = saveUser("page-owner");
        User other = saveUser("other-owner");
        termRepository.saveAndFlush(term("first", owner));
        termRepository.saveAndFlush(term("second", owner));
        Term newest = termRepository.saveAndFlush(term("third", owner));
        termRepository.saveAndFlush(term("other", other));
        entityManager.flush();
        entityManager.clear();

        Page<Term> firstPage = termRepository.findAllByUserId(
                owner.getId(), PageRequest.of(0, 2, Sort.by(Sort.Direction.DESC, "id")));

        assertThat(firstPage.getTotalElements()).isEqualTo(3);
        assertThat(firstPage.getContent()).hasSize(2);
        assertThat(firstPage.getContent().getFirst().getTermWord()).isEqualTo("third");
        assertThat(termRepository.findByIdAndUserId(newest.getId(), owner.getId()))
                .isPresent()
                .get()
                .extracting(Term::getTermWord)
                .isEqualTo("third");
        assertThat(termRepository.findByIdAndUserId(newest.getId(), other.getId())).isEmpty();
    }

    @Test
    @DisplayName("Normalized vocabulary lookup preserves language-pair and owner boundaries")
    void normalizedVocabularyLookupIsScopedToOwnerAndOrderedLanguagePair() {
        User owner = saveUser("match-owner");
        User other = saveUser("match-other");
        Term matching = term("  Hello  ", owner);
        matching = termRepository.saveAndFlush(matching);
        termRepository.saveAndFlush(term("hello", other));

        assertThat(termRepository.findByNormalizedKey(
                "hello", owner.getId(), Language.ENGLISH, Language.FRENCH))
                .isPresent()
                .get()
                .extracting(Term::getId)
                .isEqualTo(matching.getId());
        assertThat(termRepository.findByNormalizedKey(
                "hello", owner.getId(), Language.FRENCH, Language.ENGLISH)).isEmpty();
        assertThat(termRepository.findByNormalizedKey(
                "hello", other.getId(), Language.ENGLISH, Language.FRENCH))
                .isPresent();
        assertThat(termRepository.existsByNormalizedKey(
                "HELLO", owner.getId(), Language.ENGLISH, Language.FRENCH, null)).isTrue();
        assertThat(termRepository.existsByNormalizedKey(
                "HELLO", owner.getId(), Language.ENGLISH, Language.FRENCH, matching.getId())).isFalse();
    }

    @Test
    @DisplayName("Vocabulary repository can lock an owner without loading the user entity")
    void vocabularyOwnerLockReturnsOnlyTheOwnerId() {
        User owner = saveUser("lock-owner");

        assertThat(termRepository.lockUserForTermWrite(owner.getId())).contains(owner.getId());
        assertThat(termRepository.lockUserForTermWrite(Long.MAX_VALUE)).isEmpty();
    }

    @Test
    @DisplayName("Email uniqueness constraint rejects duplicate account rows")
    void emailUniqueConstraintRejectsDuplicateRows() {
        User owner = saveUser("unique-email-owner");
        String email = owner.getEmail();

        assertThatThrownBy(() -> userRepository.saveAndFlush(User.builder()
                        .username("duplicate-email")
                        .email(email)
                        .password("test-password")
                        .enabled(true)
                        .emailVerified(true)
                        .build()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("A user can have multiple provider identities and provider subjects are unique")
    void providerIdentitiesAreUniqueAndCanShareAUser() {
        User owner = saveUser("identity-owner");
        User other = saveUser("identity-other");
        userIdentityRepository.saveAndFlush(UserIdentity.builder()
                .user(owner)
                .issuer("HTTPS://accounts.google.com")
                .subject("google-subject")
                .build());
        userIdentityRepository.saveAndFlush(UserIdentity.builder()
                .user(owner)
                .issuer("HTTPS://accounts.google.com")
                .subject("google-subject-2")
                .build());

        assertThat(userIdentityRepository.findAllByUser_Id(owner.getId())).hasSize(2);
        assertThat(userIdentityRepository.findByIssuerAndSubject(
                "https://accounts.google.com", "google-subject")).isPresent();
        assertThatThrownBy(() -> userIdentityRepository.saveAndFlush(UserIdentity.builder()
                        .user(other)
                        .issuer("https://accounts.google.com")
                        .subject("google-subject")
                        .build()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("User persistence permits an account without a local password")
    void passwordlessUserCanBePersisted() {
        User socialOnlyUser = userRepository.saveAndFlush(User.builder()
                .username("passwordless")
                .email("passwordless-" + UUID.randomUUID() + "@example.invalid")
                .password(null)
                .enabled(true)
                .emailVerified(true)
                .build());
        entityManager.clear();

        assertThat(userRepository.findById(socialOnlyUser.getId()))
                .isPresent()
                .get()
                .extracting(User::getPassword)
                .isNull();
    }

    @Test
    @DisplayName("Unverified registrations remain outside users and own their verification token")
    void pendingRegistrationDoesNotCreateUserUntilVerificationAndOwnsToken() {
        String email = "pending-" + UUID.randomUUID() + "@example.invalid";
        PendingRegistration pending = pendingRegistrationRepository.saveAndFlush(PendingRegistration.builder()
                .email(email)
                .username("pending-user")
                .passwordHash("encoded-password")
                .expiresAt(Instant.now().plus(1, ChronoUnit.DAYS))
                .build());
        VerificationToken token = verificationTokenRepository.saveAndFlush(VerificationToken.builder()
                .pendingRegistration(pending)
                .tokenHash("a".repeat(64))
                .expiresAt(Instant.now().plus(3, ChronoUnit.MINUTES))
                .build());

        assertThat(userRepository.findByEmail(email)).isEmpty();
        assertThat(verificationTokenRepository.findTopByPendingRegistrationIdOrderByCreatedAtDesc(pending.getId()))
                .contains(token);
        assertThatThrownBy(() -> pendingRegistrationRepository.saveAndFlush(PendingRegistration.builder()
                        .email(email)
                        .username("duplicate-pending-user")
                        .passwordHash("encoded-password")
                        .expiresAt(Instant.now().plus(1, ChronoUnit.DAYS))
                        .build()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("Revoking a user's refresh tokens records the supplied instant")
    void revokeAllByUserEmailStoresRevocationInstant() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        RefreshToken token = refreshTokenRepository.saveAndFlush(RefreshToken.builder()
                .token(UUID.randomUUID().toString())
                .userEmail("revoke-" + UUID.randomUUID() + "@example.invalid")
                .expiryDate(now.plus(1, ChronoUnit.DAYS))
                .build());
        entityManager.clear();

        refreshTokenRepository.revokeAllByUserEmail(token.getUserEmail(), now);
        entityManager.clear();

        RefreshToken revoked = refreshTokenRepository.findById(token.getId()).orElseThrow();
        assertThat(revoked.isRevoked()).isTrue();
        assertThat(revoked.getRevokedDate()).isEqualTo(now);
    }

    private User saveUser(String prefix) {
        return userRepository.saveAndFlush(User.builder()
                .username(prefix)
                .email(prefix + "-" + UUID.randomUUID() + "@example.invalid")
                .password("test-password")
                .enabled(true)
                .emailVerified(true)
                .build());
    }

    private static Term term(String word, User owner) {
        return Term.builder()
                .termWord(word)
                .sourceLanguage(Language.ENGLISH)
                .targetLanguage(Language.FRENCH)
                .userId(owner.getId())
                .build();
    }
}