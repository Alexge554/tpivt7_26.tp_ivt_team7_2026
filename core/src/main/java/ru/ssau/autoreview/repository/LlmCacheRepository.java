package ru.ssau.autoreview.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.ssau.autoreview.entity.LlmCache;

import java.time.Instant;
import java.util.Optional;

public interface LlmCacheRepository
        extends JpaRepository<LlmCache, String> {

    Optional<LlmCache> findByCacheKeyAndExpiresAtAfter(
            String cacheKey,
            Instant now);

    /** Flushes pending changes, then detaches all entities so later reads see the new counters. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update LlmCache c
            set c.hitCount = c.hitCount + 1,
                c.lastHitAt = :now
            where c.cacheKey = :cacheKey
            and c.expiresAt > :now
            """)
    int recordHit(
            @Param("cacheKey") String cacheKey,
            @Param("now") Instant now);
}
