package ru.ssau.autoreview.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import ru.ssau.autoreview.entity.Project;

import java.util.Optional;
import java.util.UUID;

public interface ProjectRepository extends JpaRepository<Project, UUID> {

    Optional<Project> findByIdAndOwner_Id(UUID id, UUID ownerId);

    Page<Project> findAllByOwner_IdOrderByCreatedAtDesc(
        UUID ownerId,
        Pageable pageable
    );
}