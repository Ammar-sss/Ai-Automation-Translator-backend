package com.just.AiAutomationTranslater.translatorservice.vocabulary.repository;

import com.just.AiAutomationTranslater.translatorservice.common.language.Language;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.Term;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface TermRepository extends JpaRepository<Term, Long> {

    Page<Term> findAllByUserId(Long userId, Pageable pageable);

    long countByUserId(Long userId);

    @EntityGraph(attributePaths = {"termDefinitions", "termExamples", "exampleTranslations"})
    Optional<Term> findByIdAndUserId(Long id, Long userId);

    @EntityGraph(attributePaths = {"termDefinitions", "termExamples", "exampleTranslations"})
    @Query("select t from Term t where t.userId = :userId "
            + "and lower(trim(t.termWord)) = lower(trim(:termWord)) "
            + "and t.sourceLanguage = :source and t.targetLanguage = :target")
    Optional<Term> findByNormalizedKey(
            @Param("termWord") String termWord,
            @Param("userId") Long userId,
            @Param("source") Language source,
            @Param("target") Language target);

    @Query("select case when count(t) > 0 then true else false end from Term t "
            + "where t.userId = :userId "
            + "and lower(trim(t.termWord)) = lower(trim(:termWord)) "
            + "and t.sourceLanguage = :source and t.targetLanguage = :target "
            + "and (:excludedId is null or t.id <> :excludedId)")
    boolean existsByNormalizedKey(
            @Param("termWord") String termWord,
            @Param("userId") Long userId,
            @Param("source") Language source,
            @Param("target") Language target,
            @Param("excludedId") Long excludedId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Term t where t.id = :id and t.userId = :userId")
    int deleteOwned(@Param("id") Long id, @Param("userId") Long userId);

    @Query(value = "select id from users where id = :userId for update", nativeQuery = true)
    Optional<Long> lockUserForTermWrite(@Param("userId") Long userId);
}
