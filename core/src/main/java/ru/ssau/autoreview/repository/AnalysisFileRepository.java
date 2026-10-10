package ru.ssau.autoreview.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.ssau.autoreview.entity.AnalysisFile;


public interface AnalysisFileRepository extends  JpaRepository<AnalysisFile, UUID>{

    List<AnalysisFile> findAllByAnalysis_Id(UUID analysisId);
    Optional<AnalysisFile> findByAnalysis_IdAndPath(
        UUID analysisId,
        String path
    );
}
