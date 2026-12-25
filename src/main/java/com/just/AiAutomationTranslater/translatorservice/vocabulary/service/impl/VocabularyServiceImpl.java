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
import com.just.AiAutomationTranslater.translatorservice.vocabulary.service.VocabularyService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class VocabularyServiceImpl implements VocabularyService {

    private final TermRepository termRepository;
    private final VocabularyMapper vocabularyMapper;
    private final CurrentUser currentUser;
    private final MessageSource messageSource;
    @Value("${app.vocabulary.max-terms-per-user:5000}")
    private int maxTermsPerUser = 5_000;

    @Override
    @Transactional(readOnly = true)
    public TermDTO getTermById(Long id) {
        Long userId = currentUser.getId();

        Term term = termRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new NotFoundException(message("vocabulary.term.not.found")));

        return vocabularyMapper.toDto(term);
    }

    @Override
    @Transactional(readOnly = true)
    public TermDTO findTermByWordAndLanguages(
            String termWord, Language sourceLanguage, Language targetLanguage) {
        Long userId = currentUser.getId();
        Term term = termRepository.findByNormalizedKey(
                        termWord, userId, sourceLanguage, targetLanguage)
                .orElseThrow(() -> new NotFoundException(message("vocabulary.term.not.found")));
        return vocabularyMapper.toDto(term);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<TermDTO> getAllTerms(Pageable pageable) {
        Long userId = currentUser.getId();
        Sort sort = Sort.unsorted();
        for (Sort.Order order : pageable.getSort()) {
            if (!order.getProperty().equals("id") && !order.getProperty().equals("termWord")) {
                throw new BadRequestException(message("vocabulary.sort.property.unsupported"));
            }
            sort = sort.and(Sort.by(order.getDirection(), order.getProperty()));
        }
        Pageable safePageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
        Page<Term> termPage = termRepository.findAllByUserId(userId, safePageable);
        return termPage.map(vocabularyMapper::toDto);
    }

    @Override
    @Transactional
    public void deleteTermById(Long id) {
        Long userId = currentUser.getId();
        if (termRepository.deleteOwned(id, userId) == 0) {
            throw new NotFoundException(message("vocabulary.term.not.found"));
        }
    }

    @Override
    @Transactional
    public TermDTO confirmTermSave(SaveTermRequest req) {
        Long userId = currentUser.getId();
        String termWord = req.termWord().trim();
        termRepository.lockUserForTermWrite(userId)
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));

        if (termRepository.existsByNormalizedKey(
                termWord, userId, req.sourceLanguage(), req.targetLanguage(), null)) {
            throw new ConflictException(message("vocabulary.term.already.exists"));
        }
        if (termRepository.countByUserId(userId) >= maxTermsPerUser) {
            throw new ConflictException(message("vocabulary.limit.reached"));
        }

        Term term = Term.builder()
                .termWord(termWord)
                .sourceLanguage(req.sourceLanguage())
                .targetLanguage(req.targetLanguage())
                .userId(userId)
                .build();

        return saveWithDetails(req, term);
    }

    private TermDTO saveWithDetails(SaveTermRequest req, Term term) {
        if (req.termDefinitions() != null) {
            for (String defi : req.termDefinitions()) {
                TermDefinition termDefinition = new TermDefinition();
                termDefinition.setWordDefinition(defi.trim());
                term.addTermDefinition(termDefinition);
            }
        }

        String exampleSentence = trimToNull(req.exampleSentence());
        if (exampleSentence != null) {
            Example example = new Example();
            example.setExampleSentence(exampleSentence);
            term.addTermExample(example);
        }

        String exampleTranslationText = trimToNull(req.exampleTranslation());
        if (exampleTranslationText != null) {
            ExampleTranslation exampleTranslation = new ExampleTranslation();
            exampleTranslation.setExampleTranslation(exampleTranslationText);
            term.addExampleTranslation(exampleTranslation);
        }

        Term saved = termRepository.save(term);

        return vocabularyMapper.toDto(saved);
    }

    @Override
    @Transactional
    public TermDTO updateTerm(Long id, SaveTermRequest req) {
        Long userId = currentUser.getId();
        String termWord = req.termWord().trim();
        termRepository.lockUserForTermWrite(userId)
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));
        Term term = termRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new NotFoundException(message("vocabulary.term.not.found")));

        if (termRepository.existsByNormalizedKey(
                termWord, userId, req.sourceLanguage(), req.targetLanguage(), id)) {
            throw new ConflictException(message("vocabulary.term.already.exists"));
        }

        term.setTermWord(termWord);
        term.setSourceLanguage(req.sourceLanguage());
        term.setTargetLanguage(req.targetLanguage());
        term.getTermDefinitions().clear();
        term.getTermExamples().clear();
        term.getExampleTranslations().clear();

        return saveWithDetails(req, term);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }
}