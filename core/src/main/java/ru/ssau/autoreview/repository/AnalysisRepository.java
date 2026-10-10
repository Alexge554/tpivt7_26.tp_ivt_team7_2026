package ru.ssau.autoreview.repository;

import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import ru.ssau.autoreview.entity.Analysis;

public interface AnalysisRepository extends JpaRepository<Analysis, UUID> {

    Page<Analysis> findAllByProject_IdAndProject_Owner_IdOrderByCreatedAtDesc(
            UUID projectId,
            UUID ownerId,
            Pageable pageable
    );
}
