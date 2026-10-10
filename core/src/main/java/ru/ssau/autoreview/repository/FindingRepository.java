package ru.ssau.autoreview.repository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import ru.ssau.autoreview.entity.Finding;

import java.util.UUID;
public interface FindingRepository extends JpaRepository<Finding, UUID> {

    Page<Finding> findAllByAnalysis_Id(
            UUID analysisId,
            Pageable pageable
    );
}
