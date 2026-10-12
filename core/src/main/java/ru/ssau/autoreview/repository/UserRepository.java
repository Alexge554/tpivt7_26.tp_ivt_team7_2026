package ru.ssau.autoreview.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import ru.ssau.autoreview.entity.User;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByGithubId(Long githubId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            INSERT INTO users (
                id, github_id, login, name, avatar_url,
                created_at, last_login_at
            )
            VALUES (
                :id, :githubId, :login, :name, :avatarUrl,
                :now, :now
            )
            ON CONFLICT (github_id)
            DO UPDATE SET
                login = EXCLUDED.login,
                name = EXCLUDED.name,
                avatar_url = EXCLUDED.avatar_url,
                last_login_at = EXCLUDED.last_login_at
            """, nativeQuery = true)
    void upsertFromGithub(
            @Param("id") UUID id,
            @Param("githubId") Long githubId,
            @Param("login") String login,
            @Param("name") String name,
            @Param("avatarUrl") String avatarUrl,
            @Param("now") Instant now
    );
}
