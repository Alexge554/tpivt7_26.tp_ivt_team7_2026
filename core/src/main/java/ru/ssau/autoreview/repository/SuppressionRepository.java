package ru.ssau.autoreview.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.ssau.autoreview.entity.Suppression;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.UUID;

public interface SuppressionRepository
        extends JpaRepository<Suppression, UUID> {

    Optional<Suppression> findByProject_IdAndRule_IdAndFingerprint(
            UUID projectId,
            String ruleId,
            String fingerprint);

    Optional<Suppression> findBySourceFeedback_Id(UUID feedbackId);

    @EntityGraph(attributePaths = {"rule", "createdBy", "sourceFeedback", "sourceFeedback.finding",
            "sourceFeedback.finding.analysis"})
    List<Suppression> findAllByProject_IdOrderByCreatedAtDesc(UUID projectId);

    Optional<Suppression> findByIdAndProject_Owner_Id(UUID id, UUID ownerId);

    @Query("select s.rule.id, s.fingerprint from Suppression s where s.project.id = :projectId")
    List<Object[]> findKeysByProjectId(@Param("projectId") UUID projectId);
}
