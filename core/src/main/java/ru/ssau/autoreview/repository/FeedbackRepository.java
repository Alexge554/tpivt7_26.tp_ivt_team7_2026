package ru.ssau.autoreview.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.ssau.autoreview.entity.Feedback;

import java.util.Optional;
import java.util.Collection;
import java.util.List;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.ssau.autoreview.entity.enums.AnalysisStatus;
import ru.ssau.autoreview.entity.enums.FeedbackType;

public interface FeedbackRepository extends JpaRepository<Feedback, UUID> {

    Optional<Feedback> findByFinding_Id(UUID findingId);
    List<Feedback> findAllByFinding_IdIn(Collection<UUID> findingIds);
    List<Feedback> findAllByFinding_Analysis_Id(UUID analysisId);

    /** Непроверенная отметка «Исправлено»: правило, путь и отпечаток её замечания. */
    interface UncheckedFix {
        UUID getId();
        String getRuleId();
        String getPath();
        String getFingerprint();
    }

    /** Непроверенные отметки «Исправлено» из других завершённых анализов того же проекта и PR. */
    @Query("""
            select f.id as id, g.rule.id as ruleId, g.file.path as path, g.fingerprint as fingerprint
            from Feedback f join f.finding g join g.analysis a
            where f.type = :fixed and f.fixStatus is null
              and a.project.id = :projectId and a.prNumber = :prNumber and a.id <> :analysisId
              and a.status = :completed and a.expiresAt > :now
            """)
    List<UncheckedFix> findUncheckedFixes(@Param("projectId") UUID projectId, @Param("prNumber") int prNumber,
            @Param("analysisId") UUID analysisId, @Param("fixed") FeedbackType fixed,
            @Param("completed") AnalysisStatus completed, @Param("now") Instant now);
}
