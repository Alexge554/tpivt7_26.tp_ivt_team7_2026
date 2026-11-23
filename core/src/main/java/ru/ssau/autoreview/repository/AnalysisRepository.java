package ru.ssau.autoreview.repository;

import java.util.UUID;
import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import ru.ssau.autoreview.entity.Analysis;

public interface AnalysisRepository extends JpaRepository<Analysis, UUID> {
    @EntityGraph(attributePaths = "project")
    Optional<Analysis> findByIdAndOwner_IdAndExpiresAtAfter(UUID id, UUID ownerId, Instant now);


    Page<Analysis> findAllByProject_IdAndProject_Owner_IdOrderByCreatedAtDesc(
            UUID projectId,
            UUID ownerId,
            Pageable pageable
    );
}
