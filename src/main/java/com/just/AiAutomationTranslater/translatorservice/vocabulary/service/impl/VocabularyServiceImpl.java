package com.just.AiAutomationTranslater.translatorservice.vocabulary.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.UserService;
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
import com.just.AiAutomationTranslater.translatorservice.vocabulary.service.VocabularyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.modelmapper.ModelMapper;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class VocabularyServiceImpl implements  VocabularyService {

    private final TermRepository termRepository;
    private final UserRepository userRepository;
    private final ModelMapper modelMapper;
    private final UserService userService;

    @Value("${app.vocabulary.max-terms-per-user:5000}")
    private int maxTermsPerUser = 5_000;

    @Override
    @Transactional(readOnly = true)
    public TermDTO getTermById(Long id) {
        User user = userService.getCurrentUser();

        Term term = termRepository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new NotFoundException("Term not found"));

        return modelMapper.map(term, TermDTO.class);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<TermDTO> getAllTerms(Pageable pageable) {
        User user = userService.getCurrentUser();
        Sort sort = Sort.unsorted();
        for (Sort.Order order : pageable.getSort()) {
            if (!order.getProperty().equals("id") && !order.getProperty().equals("termWord")) {
                throw new BadRequestException("Unsupported vocabulary sort property");
            }
            sort = sort.and(Sort.by(order.getDirection(), order.getProperty()));
        }
        Pageable safePageable = PageRequest.of(
                pageable.getPageNumber(),
                pageable.getPageSize(),
                sort);
        Page<Term> termPage = termRepository.findAllByUserId(user.getId(), safePageable);
        return termPage.map(term -> modelMapper.map(term, TermDTO.class));

    }

    @Override
    @Transactional
    public void deleteTermById(Long id) {
        User user = userService.getCurrentUser();
        if (termRepository.deleteOwned(id, user.getId()) == 0) {
            throw new NotFoundException("Term not found");
        }
    }

    @Override
    @Transactional
    public TermDTO confirmTermSave(SaveTermRequest req) {
        User currentUser = userService.getCurrentUser();
        User user = userRepository.findByIdForUpdate(currentUser.getId())
                .orElseThrow(() -> new NotFoundException("User not found"));

        if (termRepository.existsByTermWordAndUserIdAndSourceLanguageAndTargetLanguage(
                req.getTermWord(), user.getId(), req.getSourceLanguage(), req.getTargetLanguage())) {
            throw new ConflictException("Term already exists for this language pair");
        }
        if (termRepository.countByUserId(user.getId()) >= maxTermsPerUser) {
            throw new ConflictException("Vocabulary limit reached for this account");
        }

        Term term = Term.builder()
                .termWord(req.getTermWord())
                .sourceLanguage(req.getSourceLanguage())
                .targetLanguage(req.getTargetLanguage())
                .user(user)
                .build();

        if (req.getTermDefinitions() != null) {
            for (String defi : req.getTermDefinitions()) {
                TermDefinition termDefinition = new TermDefinition();
                termDefinition.setWordDefinition(defi);
                term.addTermDefinition(termDefinition);
            }
        }

        if (req.getExampleSentence() != null) {
            Example example = new Example();
            example.setExampleSentence(req.getExampleSentence());
            term.addTermExample(example);
        }

        if (req.getExampleDefinition() != null) {
            ExampleDefinition exampleDefinition = new ExampleDefinition();
            exampleDefinition.setExampleDefinition(req.getExampleDefinition());
            term.addExampleDefinition(exampleDefinition);
        }

        Term saved = termRepository.save(term);

        return modelMapper.map(saved, TermDTO.class);
    }
}