package ru.ssau.autoreview.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.ssau.autoreview.entity.Suppression;

import java.util.Optional;
import java.util.UUID;

public interface SuppressionRepository
        extends JpaRepository<Suppression, UUID> {

    Optional<Suppression> findByProject_IdAndRule_IdAndFingerprint(
            UUID projectId,
            String ruleId,
            String fingerprint);

    Optional<Suppression> findBySourceFeedback_Id(UUID feedbackId);
}
