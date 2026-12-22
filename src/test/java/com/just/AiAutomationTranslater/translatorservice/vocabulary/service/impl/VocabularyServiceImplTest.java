package com.just.AiAutomationTranslater.translatorservice.vocabulary.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.UserService;
import com.just.AiAutomationTranslater.translatorservice.enums.Language;
import com.just.AiAutomationTranslater.translatorservice.exceptions.BadRequestException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.ConflictException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.SaveTermRequest;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.TermDTO;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.Example;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.ExampleDefinition;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.Term;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.TermDefinition;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.repository.TermRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.modelmapper.ModelMapper;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.data.domain.*;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class VocabularyServiceImplTest {

    private static final Long USER_ID = 17L;

    @Mock
    private TermRepository termRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ModelMapper modelMapper;

    @Mock
    private UserService userService;

    @Spy
    private ResourceBundleMessageSource messageSource = messageSource();

    @InjectMocks
    private VocabularyServiceImpl vocabularyService;

    private static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("languages.messages");
        messageSource.setDefaultEncoding("UTF-8");
        return messageSource;
    }

    @Test
    void getTermById_returnsOnlyTermOwnedByCurrentUser() {
        User user = currentUser();
        Term term = term("hello", user);
        TermDTO expected = termDTO("hello");
        given(userService.getCurrentUser()).willReturn(user);
        given(termRepository.findByIdAndUserId(8L, USER_ID)).willReturn(Optional.of(term));
        given(modelMapper.map(term, TermDTO.class)).willReturn(expected);

        TermDTO result = vocabularyService.getTermById(8L);

        assertThat(result).isSameAs(expected);
        verify(termRepository).findByIdAndUserId(8L, USER_ID);
    }

    @Test
    void getTermById_throwsNotFoundWhenTermDoesNotBelongToCurrentUser() {
        given(userService.getCurrentUser()).willReturn(currentUser());
        given(termRepository.findByIdAndUserId(8L, USER_ID)).willReturn(Optional.empty());

        assertThatThrownBy(() -> vocabularyService.getTermById(8L))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Term not found");

        verify(modelMapper, never()).map(any(Term.class), any());
    }

    @Test
    void findTermByWordAndLanguages_returnsOnlyTheCurrentUsersMatchingTerm() {
        User user = currentUser();
        Term term = term("hello", user);
        TermDTO expected = termDTO("hello");
        given(userService.getCurrentUser()).willReturn(user);
        given(termRepository.findByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH)).willReturn(Optional.of(term));
        given(modelMapper.map(term, TermDTO.class)).willReturn(expected);

        TermDTO result = vocabularyService.findTermByWordAndLanguages(
                "hello", Language.ENGLISH, Language.FRENCH);

        assertThat(result).isSameAs(expected);
        verify(termRepository).findByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH);
    }

    @Test
    void findTermByWordAndLanguages_returnsNotFoundForAnotherUsersTerm() {
        given(userService.getCurrentUser()).willReturn(currentUser());
        given(termRepository.findByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH)).willReturn(Optional.empty());

        assertThatThrownBy(() -> vocabularyService.findTermByWordAndLanguages(
                "hello", Language.ENGLISH, Language.FRENCH))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Term not found");
    }

    @Test
    void getAllTerms_usesCurrentUserAndMapsPageContent() {
        User user = currentUser();
        Pageable pageable = PageRequest.of(1, 10);
        Term term = term("hello", user);
        TermDTO expected = termDTO("hello");
        given(userService.getCurrentUser()).willReturn(user);
        given(termRepository.findAllByUserId(USER_ID, pageable))
                .willReturn(new PageImpl<>(List.of(term), pageable, 11));
        given(modelMapper.map(term, TermDTO.class)).willReturn(expected);

        Page<TermDTO> result = vocabularyService.getAllTerms(pageable);

        assertThat(result.getContent()).containsExactly(expected);
        assertThat(result.getTotalElements()).isEqualTo(11);
        verify(termRepository).findAllByUserId(USER_ID, pageable);
    }

    @Test
    void getAllTerms_rejectsUnknownSortProperty() {
        given(userService.getCurrentUser()).willReturn(currentUser());
        Pageable pageable = PageRequest.of(0, 20, Sort.by("unknown"));

        assertThatThrownBy(() -> vocabularyService.getAllTerms(pageable))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Unsupported vocabulary sort property");
        verify(termRepository, never()).findAllByUserId(any(), any(Pageable.class));
    }

    @Test
    void deleteTermById_deletesOwnedTerm() {
        given(userService.getCurrentUser()).willReturn(currentUser());
        given(termRepository.deleteOwned(8L, USER_ID)).willReturn(1);

        vocabularyService.deleteTermById(8L);

        verify(termRepository).deleteOwned(8L, USER_ID);
    }

    @Test
    void deleteTermById_doesNotDeleteTermNotOwnedByCurrentUser() {
        given(userService.getCurrentUser()).willReturn(currentUser());
        given(termRepository.deleteOwned(8L, USER_ID)).willReturn(0);

        assertThatThrownBy(() -> vocabularyService.deleteTermById(8L))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Term not found");

        verify(termRepository).deleteOwned(8L, USER_ID);
        verify(termRepository, never()).delete(any(Term.class));
    }

    @Test
    void confirmTermSave_rejectsDuplicateForCurrentUserAndLanguagePair() {
        User user = currentUser();
        SaveTermRequest request = saveRequest();
        given(userService.getCurrentUser()).willReturn(user);
        given(userRepository.findByIdForUpdate(USER_ID)).willReturn(Optional.of(user));
        given(termRepository.existsByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH, null)).willReturn(true);

        assertThatThrownBy(() -> vocabularyService.confirmTermSave(request))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Term already exists for this language pair");

        verify(termRepository, never()).save(any(Term.class));
        verify(modelMapper, never()).map(any(Term.class), any());
    }

    @Test
    void confirmTermSave_persistsTermAndItsDefinitionsAndExampleData() {
        User user = currentUser();
        SaveTermRequest request = saveRequest();
        TermDTO expected = termDTO("hello");
        given(userService.getCurrentUser()).willReturn(user);
        given(userRepository.findByIdForUpdate(USER_ID)).willReturn(Optional.of(user));
        given(termRepository.existsByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH, null)).willReturn(false);
        given(termRepository.countByUserId(USER_ID)).willReturn(0L);
        given(termRepository.save(any(Term.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(modelMapper.map(any(Term.class), org.mockito.ArgumentMatchers.eq(TermDTO.class)))
                .willReturn(expected);

        TermDTO result = vocabularyService.confirmTermSave(request);

        ArgumentCaptor<Term> termCaptor = ArgumentCaptor.forClass(Term.class);
        verify(termRepository).save(termCaptor.capture());
        Term saved = termCaptor.getValue();
        assertThat(result).isSameAs(expected);
        assertThat(saved.getTermWord()).isEqualTo("hello");
        assertThat(saved.getSourceLanguage()).isEqualTo(Language.ENGLISH);
        assertThat(saved.getTargetLanguage()).isEqualTo(Language.FRENCH);
        assertThat(saved.getUser()).isSameAs(user);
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
        assertThat(saved.getExampleDefinitions())
                .extracting(ExampleDefinition::getExampleDefinition)
                .containsExactly("bonjour");
        assertThat(saved.getExampleDefinitions()).allSatisfy(definition ->
                assertThat(definition.getTerm()).isSameAs(saved));
    }

    @Test
    void confirmTermSave_ignoresBlankOptionalExampleFields() {
        User user = currentUser();
        SaveTermRequest request = new SaveTermRequest();
        request.setTermWord("hello");
        request.setSourceLanguage(Language.ENGLISH);
        request.setTargetLanguage(Language.FRENCH);
        request.setTermDefinitions(Set.of("greeting"));
        request.setExampleSentence(" ");
        request.setExampleDefinition("");

        given(userService.getCurrentUser()).willReturn(user);
        given(userRepository.findByIdForUpdate(USER_ID)).willReturn(Optional.of(user));
        given(termRepository.existsByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH, null)).willReturn(false);
        given(termRepository.countByUserId(USER_ID)).willReturn(0L);
        given(termRepository.save(any(Term.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(modelMapper.map(any(Term.class), org.mockito.ArgumentMatchers.eq(TermDTO.class)))
                .willReturn(termDTO("hello"));

        vocabularyService.confirmTermSave(request);

        ArgumentCaptor<Term> termCaptor = ArgumentCaptor.forClass(Term.class);
        verify(termRepository).save(termCaptor.capture());
        assertThat(termCaptor.getValue().getTermExamples()).isEmpty();
        assertThat(termCaptor.getValue().getExampleDefinitions()).isEmpty();
    }

    @Test
    void updateTerm_ignoresBlankOptionalExampleFields() {
        User user = currentUser();
        Term existing = term("hello", user);
        SaveTermRequest request = new SaveTermRequest();
        request.setTermWord("hello");
        request.setSourceLanguage(Language.ENGLISH);
        request.setTargetLanguage(Language.FRENCH);
        request.setTermDefinitions(Set.of("greeting"));
        request.setExampleSentence("");
        request.setExampleDefinition(" ");

        given(userService.getCurrentUser()).willReturn(user);
        given(userRepository.findByIdForUpdate(USER_ID)).willReturn(Optional.of(user));
        given(termRepository.findByIdAndUserId(8L, USER_ID)).willReturn(Optional.of(existing));
        given(termRepository.existsByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH, 8L)).willReturn(false);
        given(termRepository.save(existing)).willReturn(existing);
        given(modelMapper.map(existing, TermDTO.class)).willReturn(termDTO("hello"));

        vocabularyService.updateTerm(8L, request);

        assertThat(existing.getTermExamples()).isEmpty();
        assertThat(existing.getExampleDefinitions()).isEmpty();
    }

    @Test
    void confirmTermSave_rejectsNewTermAtPerUserLimit() {
        User user = currentUser();
        given(userService.getCurrentUser()).willReturn(user);
        given(userRepository.findByIdForUpdate(USER_ID)).willReturn(Optional.of(user));
        given(termRepository.existsByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH, null)).willReturn(false);
        given(termRepository.countByUserId(USER_ID)).willReturn(5_000L);

        assertThatThrownBy(() -> vocabularyService.confirmTermSave(saveRequest()))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Vocabulary limit reached for this account");

        verify(termRepository, never()).save(any(Term.class));
    }

    @Test
    void updateTerm_replacesTermDataForAnOwnedRecord() {
        User user = currentUser();
        Term existing = term("hello", user);
        TermDTO expected = termDTO("hello");
        given(userService.getCurrentUser()).willReturn(user);
        given(userRepository.findByIdForUpdate(USER_ID)).willReturn(Optional.of(user));
        given(termRepository.findByIdAndUserId(8L, USER_ID)).willReturn(Optional.of(existing));
        given(termRepository.existsByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH, 8L)).willReturn(false);
        given(termRepository.save(existing)).willReturn(existing);
        given(modelMapper.map(existing, TermDTO.class)).willReturn(expected);

        TermDTO result = vocabularyService.updateTerm(8L, saveRequest());

        assertThat(result).isSameAs(expected);
        assertThat(existing.getTermDefinitions())
                .extracting(TermDefinition::getWordDefinition)
                .containsExactlyInAnyOrder("greeting", "salutation");
        assertThat(existing.getTermExamples())
                .extracting(Example::getExampleSentence)
                .containsExactly("hello there");
        assertThat(existing.getExampleDefinitions())
                .extracting(ExampleDefinition::getExampleDefinition)
                .containsExactly("bonjour");
        verify(termRepository).save(existing);
    }

    @Test
    void updateTerm_rejectsRecordsNotOwnedByCurrentUser() {
        given(userService.getCurrentUser()).willReturn(currentUser());
        given(userRepository.findByIdForUpdate(USER_ID)).willReturn(Optional.of(currentUser()));
        given(termRepository.findByIdAndUserId(8L, USER_ID)).willReturn(Optional.empty());

        assertThatThrownBy(() -> vocabularyService.updateTerm(8L, saveRequest()))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Term not found");

        verify(termRepository, never()).save(any(Term.class));
    }

    @Test
    void updateTerm_rejectsDuplicateKeyOwnedByTheSameUser() {
        User user = currentUser();
        given(userService.getCurrentUser()).willReturn(user);
        given(userRepository.findByIdForUpdate(USER_ID)).willReturn(Optional.of(user));
        given(termRepository.findByIdAndUserId(8L, USER_ID)).willReturn(Optional.of(term("old", user)));
        given(termRepository.existsByNormalizedKey(
                "hello", USER_ID, Language.ENGLISH, Language.FRENCH, 8L)).willReturn(true);

        assertThatThrownBy(() -> vocabularyService.updateTerm(8L, saveRequest()))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Term already exists for this language pair");

        verify(termRepository, never()).save(any(Term.class));
    }

    private User currentUser() {
        return User.builder().id(USER_ID).build();
    }

    private Term term(String termWord, User user) {
        return Term.builder()
                .id(8L)
                .termWord(termWord)
                .sourceLanguage(Language.ENGLISH)
                .targetLanguage(Language.FRENCH)
                .user(user)
                .build();
    }

    private SaveTermRequest saveRequest() {
        SaveTermRequest request = new SaveTermRequest();
        request.setTermWord("hello");
        request.setSourceLanguage(Language.ENGLISH);
        request.setTargetLanguage(Language.FRENCH);
        request.setTermDefinitions(Set.of("greeting", "salutation"));
        request.setExampleSentence("hello there");
        request.setExampleDefinition("bonjour");
        return request;
    }

    private TermDTO termDTO(String termWord) {
        TermDTO dto = new TermDTO();
        dto.setTermWord(termWord);
        return dto;
    }
}