package com.just.AiAutomationTranslater.translatorservice.vocabulary.service;

import com.just.AiAutomationTranslater.translatorservice.common.language.Language;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.SaveTermRequest;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.TermDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface VocabularyService {

    TermDTO getTermById(Long id);
    TermDTO findTermByWordAndLanguages(String termWord, Language sourceLanguage, Language targetLanguage);
    Page<TermDTO> getAllTerms(Pageable pageable);
    void deleteTermById(Long id);
    TermDTO confirmTermSave(SaveTermRequest request);
    TermDTO updateTerm(Long id, SaveTermRequest request);
}
