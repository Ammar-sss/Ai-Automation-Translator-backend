package com.just.AiAutomationTranslater.translatorservice.vocabulary.service.impl;

import com.just.AiAutomationTranslater.translatorservice.common.language.Language;
import com.just.AiAutomationTranslater.translatorservice.exceptions.BadRequestException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.ConflictException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import com.just.AiAutomationTranslater.translatorservice.security.CurrentUser;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.SaveTermRequest;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.TermDTO;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.Example;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.ExampleTranslation;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.Term;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.TermDefinition;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.mapper.VocabularyMapper;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.repository.TermRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.data.domain.*;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class VocabularyServiceImplTest {

    private static final Long USER_ID = 17L;

    @Mock
    private TermRepository termRepository;

    @Mock
    private VocabularyMapper vocabularyMapper;

    @Mock
    private CurrentUser currentUserComponent;

    @Spy
    private ResourceBundleMessageSource messageSource = messageSource();

    @InjectMocks
    private VocabularyServiceImpl vocabularyService;

    @BeforeEach
    void setCurrentUserId() {
        lenient().when(currentUserComponent.getId()).thenReturn(USER_ID);
    }

    private static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        return messageSource;
    }

    @Test
    void getTermById_returnsOnlyTermOwnedByCurrentUser() {
        Term term = term("hello");
        TermDTO expected = termDTO("hello");
        given(termRepository.findByIdAndUserId(8L, USER_ID)).willReturn(Optional.of(term));
        given(vocabularyMapper.toDto(term)).willReturn(expected);

        TermDTO result = vocabularyService.getTermById(8L);

        assertThat(result).isSameAs(expected);
        verify(termRepository).findByIdAndUserId(8L, USER_ID);
    }

    @Test
    void getTermById_throwsNotFoundWhenTermDoesNotBelongToCurrentUser() {
        given(termRepository.findByIdAndUserId(8L, USER_ID)).willReturn(Optional.empty());

        assertThatThrownBy(() -> vocabularyService.getTermById(8L))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Term not found");

        verify(vocabularyMapper, never()).toDto(any(Term.class));
    }

    @Test
    void findTermByWordAndLanguages_returnsOnlyTheCurrentUsersMatchingTerm() {
        Term term = term("hello");
        TermDTO expected = termDTO("hello");
        given(termRepository.findByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH)).willReturn(Optional.of(term));
        given(vocabularyMapper.toDto(term)).willReturn(expected);

        TermDTO result = vocabularyService.findTermByWordAndLanguages(
                "hello", Language.ENGLISH, Language.FRENCH);

        assertThat(result).isSameAs(expected);
        verify(termRepository).findByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH);
    }

    @Test
    void findTermByWordAndLanguages_returnsNotFoundForAnotherUsersTerm() {
        given(termRepository.findByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH)).willReturn(Optional.empty());

        assertThatThrownBy(() -> vocabularyService.findTermByWordAndLanguages(
                "hello", Language.ENGLISH, Language.FRENCH))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Term not found");
    }

    @Test
    void getAllTerms_usesCurrentUserAndMapsPageContent() {
        Pageable pageable = PageRequest.of(1, 10);
        Term term = term("hello");
        TermDTO expected = termDTO("hello");
        given(termRepository.findAllByUserId(USER_ID, pageable))
                .willReturn(new PageImpl<>(List.of(term), pageable, 11));
        given(vocabularyMapper.toDto(term)).willReturn(expected);

        Page<TermDTO> result = vocabularyService.getAllTerms(pageable);

        assertThat(result.getContent()).containsExactly(expected);
        assertThat(result.getTotalElements()).isEqualTo(11);
        verify(termRepository).findAllByUserId(USER_ID, pageable);
    }

    @Test
    void getAllTerms_rejectsUnknownSortProperty() {
        Pageable pageable = PageRequest.of(0, 20, Sort.by("unknown"));

        assertThatThrownBy(() -> vocabularyService.getAllTerms(pageable))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Unsupported vocabulary sort property");
        verify(termRepository, never()).findAllByUserId(any(), any(Pageable.class));
    }

    @Test
    void deleteTermById_deletesOwnedTerm() {
        given(termRepository.deleteOwned(8L, USER_ID)).willReturn(1);

        vocabularyService.deleteTermById(8L);

        verify(termRepository).deleteOwned(8L, USER_ID);
    }

    @Test
    void deleteTermById_doesNotDeleteTermNotOwnedByCurrentUser() {
        given(termRepository.deleteOwned(8L, USER_ID)).willReturn(0);

        assertThatThrownBy(() -> vocabularyService.deleteTermById(8L))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Term not found");

        verify(termRepository).deleteOwned(8L, USER_ID);
        verify(termRepository, never()).delete(any(Term.class));
    }

    @Test
    void confirmTermSave_rejectsDuplicateForCurrentUserAndLanguagePair() {
        SaveTermRequest request = saveRequest();
        given(termRepository.lockUserForTermWrite(USER_ID)).willReturn(Optional.of(USER_ID));
        given(termRepository.existsByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH, null)).willReturn(true);

        assertThatThrownBy(() -> vocabularyService.confirmTermSave(request))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Term already exists for this language pair");

        verify(termRepository, never()).save(any(Term.class));
        verify(vocabularyMapper, never()).toDto(any(Term.class));
    }

    @Test
    void confirmTermSave_persistsTermAndItsDefinitionsAndExampleData() {
        SaveTermRequest request = new SaveTermRequest(
                "  hello  ", Language.ENGLISH, Language.FRENCH, " hello there ",
                Set.of(" greeting ", " salutation "), " bonjour ");
        TermDTO expected = termDTO("hello");
        given(termRepository.lockUserForTermWrite(USER_ID)).willReturn(Optional.of(USER_ID));
        given(termRepository.existsByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH, null)).willReturn(false);
        given(termRepository.countByUserId(USER_ID)).willReturn(0L);
        given(termRepository.save(any(Term.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(vocabularyMapper.toDto(any(Term.class))).willReturn(expected);

        TermDTO result = vocabularyService.confirmTermSave(request);

        ArgumentCaptor<Term> termCaptor = ArgumentCaptor.forClass(Term.class);
        verify(termRepository).save(termCaptor.capture());
        Term saved = termCaptor.getValue();
        assertThat(result).isSameAs(expected);
        assertThat(saved.getTermWord()).isEqualTo("hello");
        assertThat(saved.getSourceLanguage()).isEqualTo(Language.ENGLISH);
        assertThat(saved.getTargetLanguage()).isEqualTo(Language.FRENCH);
        assertThat(saved.getUserId()).isEqualTo(USER_ID);
        assertThat(saved.getTermDefinitions())
                .extracting(TermDefinition::getWordDefinition)
                .containsExactlyInAnyOrder("greeting", "salutation");
        assertThat(saved.getTermDefinitions()).allSatisfy(definition ->
                assertThat(definition.getTerm()).isSameAs(saved));
        assertThat(saved.getTermExamples())
                .extracting(Example::getExampleSentence)
                .containsExactly("hello there");
        assertThat(saved.getTermExamples()).allSatisfy(example ->
                assertThat(example.getTerm()).isSameAs(saved));
        assertThat(saved.getExampleTranslations())
                .extracting(ExampleTranslation::getExampleTranslation)
                .containsExactly("bonjour");
        assertThat(saved.getExampleTranslations()).allSatisfy(translation ->
                assertThat(translation.getTerm()).isSameAs(saved));
    }

    @Test
    void confirmTermSave_ignoresBlankOptionalExampleFields() {
        SaveTermRequest request = new SaveTermRequest(
                "hello", Language.ENGLISH, Language.FRENCH, " ", Set.of("greeting"), "");

        given(termRepository.lockUserForTermWrite(USER_ID)).willReturn(Optional.of(USER_ID));
        given(termRepository.existsByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH, null)).willReturn(false);
        given(termRepository.countByUserId(USER_ID)).willReturn(0L);
        given(termRepository.save(any(Term.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(vocabularyMapper.toDto(any(Term.class))).willReturn(termDTO("hello"));

        vocabularyService.confirmTermSave(request);

        ArgumentCaptor<Term> termCaptor = ArgumentCaptor.forClass(Term.class);
        verify(termRepository).save(termCaptor.capture());
        assertThat(termCaptor.getValue().getTermExamples()).isEmpty();
        assertThat(termCaptor.getValue().getExampleTranslations()).isEmpty();
    }

    @Test
    void updateTerm_ignoresBlankOptionalExampleFields() {
        Term existing = term("hello");
        SaveTermRequest request = new SaveTermRequest(
                "hello", Language.ENGLISH, Language.FRENCH, "", Set.of("greeting"), " ");

        given(termRepository.lockUserForTermWrite(USER_ID)).willReturn(Optional.of(USER_ID));
        given(termRepository.findByIdAndUserId(8L, USER_ID)).willReturn(Optional.of(existing));
        given(termRepository.existsByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH, 8L)).willReturn(false);
        given(termRepository.save(existing)).willReturn(existing);
        given(vocabularyMapper.toDto(existing)).willReturn(termDTO("hello"));

        vocabularyService.updateTerm(8L, request);

        assertThat(existing.getTermExamples()).isEmpty();
        assertThat(existing.getExampleTranslations()).isEmpty();
    }

    @Test
    void confirmTermSave_rejectsNewTermAtPerUserLimit() {
        given(termRepository.lockUserForTermWrite(USER_ID)).willReturn(Optional.of(USER_ID));
        given(termRepository.existsByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH, null)).willReturn(false);
        given(termRepository.countByUserId(USER_ID)).willReturn(5_000L);

        assertThatThrownBy(() -> vocabularyService.confirmTermSave(saveRequest()))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Vocabulary limit reached for this account");

        verify(termRepository, never()).save(any(Term.class));
    }

    @Test
    void confirmTermSave_usesConfiguredPerUserLimit() {
        ReflectionTestUtils.setField(vocabularyService, "maxTermsPerUser", 2);
        given(termRepository.lockUserForTermWrite(USER_ID)).willReturn(Optional.of(USER_ID));
        given(termRepository.existsByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH, null)).willReturn(false);
        given(termRepository.countByUserId(USER_ID)).willReturn(2L);

        assertThatThrownBy(() -> vocabularyService.confirmTermSave(saveRequest()))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Vocabulary limit reached for this account");

        verify(termRepository, never()).save(any(Term.class));
    }

    @Test
    void updateTerm_replacesTermDataForAnOwnedRecord() {
        Term existing = term("hello");
        TermDTO expected = termDTO("hello");
        given(termRepository.lockUserForTermWrite(USER_ID)).willReturn(Optional.of(USER_ID));
        given(termRepository.findByIdAndUserId(8L, USER_ID)).willReturn(Optional.of(existing));
        given(termRepository.existsByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH, 8L)).willReturn(false);
        given(termRepository.save(existing)).willReturn(existing);
        given(vocabularyMapper.toDto(existing)).willReturn(expected);

        TermDTO result = vocabularyService.updateTerm(8L, saveRequest());

        assertThat(result).isSameAs(expected);
        assertThat(existing.getTermDefinitions())
                .extracting(TermDefinition::getWordDefinition)
                .containsExactlyInAnyOrder("greeting", "salutation");
        assertThat(existing.getTermExamples())
                .extracting(Example::getExampleSentence)
                .containsExactly("hello there");
        assertThat(existing.getExampleTranslations())
                .extracting(ExampleTranslation::getExampleTranslation)
                .containsExactly("bonjour");
        verify(termRepository).save(existing);
    }

    @Test
    void updateTerm_rejectsRecordsNotOwnedByCurrentUser() {
        given(termRepository.lockUserForTermWrite(USER_ID)).willReturn(Optional.of(USER_ID));
        given(termRepository.findByIdAndUserId(8L, USER_ID)).willReturn(Optional.empty());

        assertThatThrownBy(() -> vocabularyService.updateTerm(8L, saveRequest()))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Term not found");

        verify(termRepository, never()).save(any(Term.class));
    }

    @Test
    void updateTerm_rejectsDuplicateKeyOwnedByTheSameUser() {
        given(termRepository.lockUserForTermWrite(USER_ID)).willReturn(Optional.of(USER_ID));
        given(termRepository.findByIdAndUserId(8L, USER_ID)).willReturn(Optional.of(term("old")));
        given(termRepository.existsByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH, 8L)).willReturn(true);

        assertThatThrownBy(() -> vocabularyService.updateTerm(8L, saveRequest()))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Term already exists for this language pair");

        verify(termRepository, never()).save(any(Term.class));
    }

    private Term term(String termWord) {
        return Term.builder()
                .id(8L)
                .termWord(termWord)
                .sourceLanguage(Language.ENGLISH)
                .targetLanguage(Language.FRENCH)
                .userId(USER_ID)
                .build();
    }

    private SaveTermRequest saveRequest() {
        return new SaveTermRequest(
                "hello", Language.ENGLISH, Language.FRENCH, "hello there",
                Set.of("greeting", "salutation"), "bonjour");
    }

    private TermDTO termDTO(String termWord) {
        return new TermDTO(8L, termWord, Language.ENGLISH, Language.FRENCH, Set.of(), Set.of(), Set.of());
    }
}