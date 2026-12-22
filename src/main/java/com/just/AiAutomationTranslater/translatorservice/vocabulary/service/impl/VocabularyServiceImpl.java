package com.just.AiAutomationTranslater.translatorservice.vocabulary.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.UserService;
import com.just.AiAutomationTranslater.translatorservice.exceptions.BadRequestException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.ConflictException;
import com.just.AiAutomationTranslater.translatorservice.exceptions.NotFoundException;
import com.just.AiAutomationTranslater.translatorservice.enums.Language;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.SaveTermRequest;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.TermDTO;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.Example;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.ExampleDefinition;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.Term;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.TermDefinition;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.repository.TermRepository;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.service.VocabularyService;
import lombok.RequiredArgsConstructor;
import org.modelmapper.ModelMapper;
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
public class VocabularyServiceImpl implements  VocabularyService {

    private final TermRepository termRepository;
    private final UserRepository userRepository;
    private final ModelMapper modelMapper;
    private final UserService userService;
    private final MessageSource messageSource;

    @Override
    @Transactional(readOnly = true)
    public TermDTO getTermById(Long id) {
        User user = userService.getCurrentUser();

        Term term = termRepository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new NotFoundException(message("vocabulary.term.not.found")));

        return modelMapper.map(term, TermDTO.class);
    }

    @Override
    @Transactional(readOnly = true)
    public TermDTO findTermByWordAndLanguages(
            String termWord, Language sourceLanguage, Language targetLanguage) {
        User user = userService.getCurrentUser();
        Term term = termRepository.findByNormalizedKey(
                        termWord, user.getId(), sourceLanguage, targetLanguage)
                .orElseThrow(() -> new NotFoundException(message("vocabulary.term.not.found")));
        return modelMapper.map(term, TermDTO.class);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<TermDTO> getAllTerms(Pageable pageable) {
        User user = userService.getCurrentUser();
        Sort sort = Sort.unsorted();
        for (Sort.Order order : pageable.getSort()) {
            if (!order.getProperty().equals("id") && !order.getProperty().equals("termWord")) {
                throw new BadRequestException(message("vocabulary.sort.property.unsupported"));
            }
            sort = sort.and(Sort.by(order.getDirection(), order.getProperty()));
        }
        Pageable safePageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
        Page<Term> termPage = termRepository.findAllByUserId(user.getId(), safePageable);
        return termPage.map(term -> modelMapper.map(term, TermDTO.class));
    }

    @Override
    @Transactional
    public void deleteTermById(Long id) {
        User user = userService.getCurrentUser();
        if (termRepository.deleteOwned(id, user.getId()) == 0) {
            throw new NotFoundException(message("vocabulary.term.not.found"));
        }
    }

    @Override
    @Transactional
    public TermDTO confirmTermSave(SaveTermRequest req) {
        User currentUser = userService.getCurrentUser();
        User user = userRepository.findByIdForUpdate(currentUser.getId())
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));

        if (termRepository.existsByNormalizedKey(
                req.getTermWord(), user.getId(), req.getSourceLanguage(), req.getTargetLanguage(), null)) {
            throw new ConflictException(message("vocabulary.term.already.exists"));
        }
        int maxTermsPerUser = 5_000;
        if (termRepository.countByUserId(user.getId()) >= maxTermsPerUser) {
            throw new ConflictException(message("vocabulary.limit.reached"));
        }

        Term term = Term.builder()
                .termWord(req.getTermWord())
                .sourceLanguage(req.getSourceLanguage())
                .targetLanguage(req.getTargetLanguage())
                .user(user)
                .build();

        return getTermDTO(req, term);
    }

    private TermDTO getTermDTO(SaveTermRequest req, Term term) {
        if (req.getTermDefinitions() != null) {
            for (String defi : req.getTermDefinitions()) {
                TermDefinition termDefinition = new TermDefinition();
                termDefinition.setWordDefinition(defi);
                term.addTermDefinition(termDefinition);
            }
        }

        if (req.getExampleSentence() != null && !req.getExampleSentence().isBlank()) {
            Example example = new Example();
            example.setExampleSentence(req.getExampleSentence());
            term.addTermExample(example);
        }

        if (req.getExampleDefinition() != null && !req.getExampleDefinition().isBlank()) {
            ExampleDefinition exampleDefinition = new ExampleDefinition();
            exampleDefinition.setExampleDefinition(req.getExampleDefinition());
            term.addExampleDefinition(exampleDefinition);
        }

        Term saved = termRepository.save(term);

        return modelMapper.map(saved, TermDTO.class);
    }

    @Override
    @Transactional
    public TermDTO updateTerm(Long id, SaveTermRequest req) {
        User currentUser = userService.getCurrentUser();
        User user = userRepository.findByIdForUpdate(currentUser.getId())
                .orElseThrow(() -> new NotFoundException(message("user.not.found")));
        Term term = termRepository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new NotFoundException(message("vocabulary.term.not.found")));

        if (termRepository.existsByNormalizedKey(
                req.getTermWord(), user.getId(), req.getSourceLanguage(), req.getTargetLanguage(), id)) {
            throw new ConflictException(message("vocabulary.term.already.exists"));
        }

        term.setTermWord(req.getTermWord());
        term.setSourceLanguage(req.getSourceLanguage());
        term.setTargetLanguage(req.getTargetLanguage());
        term.getTermDefinitions().clear();
        term.getTermExamples().clear();
        term.getExampleDefinitions().clear();

        return getTermDTO(req, term);
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }
}