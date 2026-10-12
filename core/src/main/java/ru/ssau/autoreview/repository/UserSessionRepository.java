package ru.ssau.autoreview.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import ru.ssau.autoreview.entity.UserSession;

public interface UserSessionRepository extends JpaRepository<UserSession, UUID> {

    Optional<UserSession> findByTokenHash(String tokenHash);

    /** Flushes pending changes, then detaches all entities so later reads see the revocation. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update UserSession s
            set s.revokedAt = :revokedAt
            where s.tokenHash = :tokenHash
            and s.revokedAt is null
            """)
    int revokeByTokenHash(
            @Param("tokenHash") String tokenHash,
            @Param("revokedAt") Instant revokedAt);
}
