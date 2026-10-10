package ru.ssau.autoreview.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.ssau.autoreview.entity.PrComment;
import ru.ssau.autoreview.entity.enums.PrCommentKind;

import java.util.Optional;
import java.util.UUID;

public interface PrCommentRepository
        extends JpaRepository<PrComment, UUID> {

    Optional<PrComment> findByRepoFullNameAndPrNumberAndKindAndFingerprint(
            String repoFullName,
            Integer prNumber,
            PrCommentKind kind,
            String fingerprint);
}
