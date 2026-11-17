package ru.ssau.autoreview.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.ssau.autoreview.entity.Project;

import java.util.Optional;
import java.util.UUID;

public interface ProjectRepository extends JpaRepository<Project, UUID> {

    Optional<Project> findByIdAndOwner_Id(UUID id, UUID ownerId);

    @Query("select p from Project p where p.owner.id = :ownerId order by p.lastAnalysisAt desc nulls last, p.createdAt desc, p.id")
    Page<Project> findAllByOwner_IdOrderByLastAnalysisAtDesc(
        @Param("ownerId") UUID ownerId,
        Pageable pageable
    );

    /** Поиск по подстроке названия; {@code pattern} уже в нижнем регистре, с экранированными %, _ и \\. */
    @Query(value = "select p from Project p where p.owner.id = :ownerId and lower(p.name) like :pattern escape '\\' "
            + "order by p.lastAnalysisAt desc nulls last, p.createdAt desc, p.id",
            countQuery = "select count(p) from Project p where p.owner.id = :ownerId "
            + "and lower(p.name) like :pattern escape '\\'")
    Page<Project> searchByOwner(
        @Param("ownerId") UUID ownerId,
        @Param("pattern") String pattern,
        Pageable pageable
    );

    boolean existsByOwner_IdAndNameIgnoreCase(UUID ownerId, String name);
}
