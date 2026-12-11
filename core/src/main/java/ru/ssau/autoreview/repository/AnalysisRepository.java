package ru.ssau.autoreview.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.time.Instant;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import ru.ssau.autoreview.entity.Analysis;
import ru.ssau.autoreview.entity.enums.AnalysisStatus;

public interface AnalysisRepository extends JpaRepository<Analysis, UUID> {
    @EntityGraph(attributePaths = "project")
    Optional<Analysis> findByIdAndOwner_IdAndExpiresAtAfter(UUID id, UUID ownerId, Instant now);


    interface LatestProjectAnalysis {
        UUID getProjectId();
        UUID getAnalysisId();
    }

    @Query(value = """
            select distinct on (a.project_id) a.project_id as "projectId", a.id as "analysisId"
            from analyses a
            where a.owner_id = :ownerId and a.project_id in (:projectIds) and a.expires_at > :now
            order by a.project_id, a.created_at desc, a.id desc
            """, nativeQuery = true)
    List<LatestProjectAnalysis> findLatestForProjects(@Param("ownerId") UUID ownerId,
            @Param("projectIds") Collection<UUID> projectIds, @Param("now") Instant now);

    Page<Analysis> findAllByProject_IdAndProject_Owner_IdOrderByCreatedAtDesc(
            UUID projectId,
            UUID ownerId,
            Pageable pageable
    );

    /** Смена статуса под блокировкой строки: отмена и завершение не перезаписывают друг друга. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Analysis a where a.id = :id")
    Optional<Analysis> findLockedById(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Analysis a where a.id = :id and a.owner.id = :ownerId and a.expiresAt > :now")
    Optional<Analysis> findLockedOwned(@Param("id") UUID id, @Param("ownerId") UUID ownerId, @Param("now") Instant now);

    @Query("select a.status from Analysis a where a.id = :id")
    Optional<AnalysisStatus> findStatusById(@Param("id") UUID id);

    List<Analysis> findAllByStatusIn(Collection<AnalysisStatus> statuses);

    /** Завершённые анализы, чей исходный код хранится дольше срока: время окончания (или создания) до cutoff. */
    @Query("""
            select a.id from Analysis a
            where a.codeDeletedAt is null and a.status in :finished
              and coalesce(a.finishedAt, a.createdAt) < :cutoff
            order by a.createdAt""")
    List<UUID> findCodeExpired(@Param("finished") Collection<AnalysisStatus> finished, @Param("cutoff") Instant cutoff,
            Pageable page);

    @org.springframework.data.jpa.repository.Modifying
    @Query("update Analysis a set a.codeDeletedAt = :at where a.id = :id and a.codeDeletedAt is null")
    int markCodeDeleted(@Param("id") UUID id, @Param("at") Instant at);
}
