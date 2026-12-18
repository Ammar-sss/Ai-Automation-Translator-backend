package com.just.AiAutomationTranslater.translatorservice.vocabulary.controller;

import com.just.AiAutomationTranslater.translatorservice.res.Response;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.SaveTermRequest;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.dto.TermDTO;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.service.VocabularyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/vocabulary")
public class VocabularyController {

    private final VocabularyService vocabularyService;

    @PostMapping
    public ResponseEntity<Response<TermDTO>> confirmTermSave(@Valid @RequestBody SaveTermRequest request) {
        TermDTO termDTO = vocabularyService.confirmTermSave(request);
        return ResponseEntity.ok(Response.ok(termDTO, "Term saved successfully"));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Response<TermDTO>> getTermById(@Valid @PathVariable Long id) {
        TermDTO termDTO = vocabularyService.getTermById(id);
        return ResponseEntity.ok(Response.ok(termDTO, "Term retrieved successfully by id"));
    }

    @GetMapping
    public ResponseEntity<Response<Page<TermDTO>>> getAllTerms(
            @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.DESC) Pageable pageable) {
        Page<TermDTO> termPage = vocabularyService.getAllTerms(pageable);
        return ResponseEntity.ok(Response.ok(termPage, "All Term retrieved successfully"));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Response<Void>> deleteTermById(@Valid @PathVariable Long id) {
        vocabularyService.deleteTermById(id);
        return ResponseEntity.ok(Response.message(200, "Term deleted successfully by id"));
    }
}
