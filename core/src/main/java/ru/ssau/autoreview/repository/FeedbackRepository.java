package ru.ssau.autoreview.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.ssau.autoreview.entity.Feedback;

import java.util.Optional;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface FeedbackRepository extends JpaRepository<Feedback, UUID> {

    Optional<Feedback> findByFinding_Id(UUID findingId);
    List<Feedback> findAllByFinding_IdIn(Collection<UUID> findingIds);
    List<Feedback> findAllByFinding_Analysis_Id(UUID analysisId);
}
