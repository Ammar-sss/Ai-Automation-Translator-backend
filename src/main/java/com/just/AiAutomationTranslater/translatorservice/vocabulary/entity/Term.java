package com.just.AiAutomationTranslater.translatorservice.vocabulary.entity;

import com.just.AiAutomationTranslater.translatorservice.common.language.Language;
import jakarta.persistence.*;
import lombok.*;

import java.util.HashSet;
import java.util.Set;

@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "terms")
public class Term {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String termWord;

    @Builder.Default
    @OneToMany(mappedBy = "term", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<TermDefinition> termDefinitions = new HashSet<>();

    @Builder.Default
    @OneToMany(mappedBy = "term", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<Example> termExamples = new HashSet<>();

    @Builder.Default
    @OneToMany(mappedBy = "term", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<ExampleTranslation> exampleTranslations = new HashSet<>();

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private Language sourceLanguage;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private Language targetLanguage;

    public void addTermDefinition(TermDefinition d) {
        termDefinitions.add(d);
        d.setTerm(this);
    }

    public void removeTermDefinition(TermDefinition d) {
        termDefinitions.remove(d);
        d.setTerm(null);
    }

    public void addTermExample(Example e) {
        termExamples.add(e);
        e.setTerm(this);
    }

    public void removeTermExample(Example e) {
        termExamples.remove(e);
        e.setTerm(null);
    }

    public void addExampleTranslation(ExampleTranslation d) {
        exampleTranslations.add(d);
        d.setTerm(this);
    }

    public void removeExampleTranslation(ExampleTranslation d) {
        exampleTranslations.remove(d);
        d.setTerm(null);
    }
}
