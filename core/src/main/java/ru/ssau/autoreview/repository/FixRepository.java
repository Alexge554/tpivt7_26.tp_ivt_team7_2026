package ru.ssau.autoreview.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.ssau.autoreview.entity.Fix;

import java.util.List;
import java.util.UUID;

public interface FixRepository extends JpaRepository<Fix, UUID> {

    List<Fix> findAllByFinding_IdOrderByCreatedAtDesc(UUID findingId);
}
