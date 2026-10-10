package ru.ssau.autoreview.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.ssau.autoreview.entity.Feedback;

import java.util.Optional;
import java.util.UUID;

public interface FeedbackRepository extends JpaRepository<Feedback, UUID> {

    Optional<Feedback> findByFinding_Id(UUID findingId);
}
