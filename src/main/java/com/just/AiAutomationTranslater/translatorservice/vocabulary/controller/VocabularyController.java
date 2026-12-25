package com.just.AiAutomationTranslater.translatorservice.vocabulary.controller;

import com.just.AiAutomationTranslater.translatorservice.common.language.Language;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiPaths;
import com.just.AiAutomationTranslater.translatorservice.common.web.Response;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.SaveTermRequest;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.TermDTO;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.service.VocabularyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping(ApiPaths.VOCABULARY)
public class VocabularyController {

    private final VocabularyService vocabularyService;
    private final MessageSource messageSource;

    @PostMapping
    public ResponseEntity<Response<TermDTO>> confirmTermSave(@Valid @RequestBody SaveTermRequest request) {
        TermDTO termDTO = vocabularyService.confirmTermSave(request);
        return ResponseEntity.ok(Response.ok(termDTO, message("vocabulary.term.saved")));
    }

    @GetMapping(ApiPaths.Vocabulary.MATCH_PATH)
    public ResponseEntity<Response<TermDTO>> findTermByWordAndLanguages(
            @RequestParam String termWord,
            @RequestParam Language sourceLanguage,
            @RequestParam Language targetLanguage) {
        TermDTO termDTO = vocabularyService.findTermByWordAndLanguages(
                termWord, sourceLanguage, targetLanguage);
        return ResponseEntity.ok(Response.ok(termDTO, message("vocabulary.term.matched")));
    }

    @PutMapping(ApiPaths.Vocabulary.TERM_ID_PATH)
    public ResponseEntity<Response<TermDTO>> updateTerm(
            @PathVariable Long id,
            @Valid @RequestBody SaveTermRequest request) {
        TermDTO termDTO = vocabularyService.updateTerm(id, request);
        return ResponseEntity.ok(Response.ok(termDTO, message("vocabulary.term.updated")));
    }

    @GetMapping(ApiPaths.Vocabulary.TERM_ID_PATH)
    public ResponseEntity<Response<TermDTO>> getTermById(@Valid @PathVariable Long id) {
        TermDTO termDTO = vocabularyService.getTermById(id);
        return ResponseEntity.ok(Response.ok(termDTO, message("vocabulary.term.retrieved")));
    }

    @GetMapping
    public ResponseEntity<Response<Page<TermDTO>>> getAllTerms(
            @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.DESC) Pageable pageable) {
        Page<TermDTO> termPage = vocabularyService.getAllTerms(pageable);
        return ResponseEntity.ok(Response.ok(termPage, message("vocabulary.terms.retrieved.all")));
    }

    @DeleteMapping(ApiPaths.Vocabulary.TERM_ID_PATH)
    public ResponseEntity<Response<Void>> deleteTermById(@Valid @PathVariable Long id) {
        vocabularyService.deleteTermById(id);
        return ResponseEntity.ok(Response.message(200, message("vocabulary.term.deleted")));
    }

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }
}
