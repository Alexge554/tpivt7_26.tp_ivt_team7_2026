package ru.ssau.autoreview.repository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.ssau.autoreview.entity.Finding;
import ru.ssau.autoreview.entity.enums.RuleCategory;
import ru.ssau.autoreview.entity.enums.Severity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
public interface FindingRepository extends JpaRepository<Finding, UUID> {

    Page<Finding> findAllByAnalysis_Id(
            UUID analysisId,
            Pageable pageable
    );

    String FILTER = """
            from Finding f
            where f.analysis.id = :analysisId and f.confidence >= :threshold
              and (:includeSuppressed = true or f.suppressed = false)
              and f.severity in :severities
              and (:category is null or f.rule.category = :category)
              and (:ruleId is null or f.rule.id = :ruleId)
              and (:path = '' or locate(lower(:path), lower(f.file.path)) > 0)
            """;

    @EntityGraph(attributePaths = {"file", "rule"})
    @Query(value = "select f " + FILTER, countQuery = "select count(f) " + FILTER)
    Page<Finding> searchReport(@Param("analysisId") UUID analysisId, @Param("threshold") BigDecimal threshold,
            @Param("includeSuppressed") boolean includeSuppressed, @Param("severities") Set<Severity> severities,
            @Param("category") RuleCategory category, @Param("ruleId") String ruleId,
            @Param("path") String path, Pageable pageable);

    @Query("select count(f) " + FILTER)
    long countReport(@Param("analysisId") UUID analysisId, @Param("threshold") BigDecimal threshold,
            @Param("includeSuppressed") boolean includeSuppressed, @Param("severities") Set<Severity> severities,
            @Param("category") RuleCategory category, @Param("ruleId") String ruleId, @Param("path") String path);

    @EntityGraph(attributePaths = {"file", "rule"})
    List<Finding> findAllByAnalysis_Id(UUID analysisId, Sort sort);

    @EntityGraph(attributePaths = {"analysis", "file", "rule"})
    Optional<Finding> findByIdAndAnalysis_Owner_IdAndAnalysis_ExpiresAtAfter(UUID id, UUID ownerId, Instant now);
}
