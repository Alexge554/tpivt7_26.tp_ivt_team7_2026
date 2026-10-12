package ru.ssau.autoreview;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.context.ActiveProfiles;

import jakarta.persistence.EntityManager;
import ru.ssau.autoreview.dto.auth.CreatedSession;
import ru.ssau.autoreview.dto.auth.GithubProfile;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.entity.UserSession;
import ru.ssau.autoreview.repository.UserSessionRepository;
import ru.ssau.autoreview.security.SessionTokenService;
import ru.ssau.autoreview.service.GithubUserService;
import ru.ssau.autoreview.service.UserSessionService;

import static org.junit.jupiter.api.Assertions.*;

/** Uses the dedicated test PostgreSQL; each test rolls its records back. */
@SpringBootTest
@Transactional
@Tag("postgres")
@ActiveProfiles("test")
class GithubSessionPersistenceTests {

    @Autowired private GithubUserService githubUsers;
    @Autowired private UserSessionService sessions;
    @Autowired private UserSessionRepository sessionRepository;
    @Autowired private SessionTokenService tokens;
    @Autowired private EntityManager entityManager;

    @Test
    void repeatedGithubLoginPreservesUserIdAndCreationTime() {
        long githubId = testGithubId();
        User first = githubUsers.registerOrUpdate(
                new GithubProfile(githubId, "test-first", "First", null));
        UUID id = first.getId();
        Instant createdAt = first.getCreatedAt();

        User second = githubUsers.registerOrUpdate(
                new GithubProfile(githubId, "test-second", "Second", "https://example.test/avatar"));

        assertEquals(id, second.getId());
        assertEquals(createdAt, second.getCreatedAt());
        assertEquals("test-second", second.getLogin());
        assertEquals("Second", second.getName());
        assertEquals("https://example.test/avatar", second.getAvatarUrl());
        assertNotNull(second.getLastLoginAt());
    }

    @Test
    void postgresStoresHashAndHibernateGeneratesSessionId() {
        User user = testUser();
        CreatedSession created = sessions.create(user.getId());
        entityManager.flush();
        entityManager.clear();

        UserSession stored = sessionRepository.findByTokenHash(tokens.hashToken(created.token()))
                .orElseThrow();
        assertNotNull(stored.getId());
        assertEquals(user.getId(), stored.getUser().getId());
        assertNotEquals(created.token(), stored.getTokenHash());
        assertEquals(Duration.ofDays(14),
                Duration.between(stored.getCreatedAt(), stored.getExpiresAt()));
        assertEquals(user.getId(), sessions.findActiveUserId(created.token()).orElseThrow());
    }

    @Test
    void revocationIsPersistentAndRepeatedLogoutPreservesFirstRevocationTime() {
        CreatedSession created = sessions.create(testUser().getId());
        entityManager.flush();
        UserSession loaded = sessionRepository.findByTokenHash(tokens.hashToken(created.token()))
                .orElseThrow();
        assertNull(loaded.getRevokedAt());
        assertTrue(sessions.findActiveUserId(created.token()).isPresent());
        sessions.revoke(created.token());
        assertFalse(entityManager.contains(loaded));
        assertTrue(sessions.findActiveUserId(created.token()).isEmpty());
        Instant firstRevocation = sessionRepository.findByTokenHash(tokens.hashToken(created.token()))
                .orElseThrow().getRevokedAt();
        assertNotNull(firstRevocation);
        assertTrue(sessions.findActiveUserId(created.token()).isEmpty());

        sessions.revoke(created.token());

        assertEquals(firstRevocation,
                sessionRepository.findByTokenHash(tokens.hashToken(created.token()))
                        .orElseThrow().getRevokedAt());
    }

    @Test
    void expiredSessionDoesNotInvalidateAnotherDevice() {
        User user = testUser();
        String expiredToken = tokens.generateToken();
        sessionRepository.save(new UserSession(null, user, tokens.hashToken(expiredToken),
                Instant.EPOCH, Instant.EPOCH.plusSeconds(1), null));
        CreatedSession second = sessions.create(user.getId());
        entityManager.flush();
        entityManager.clear();

        assertTrue(sessions.findActiveUserId(expiredToken).isEmpty());
        assertEquals(user.getId(), sessions.findActiveUserId(second.token()).orElseThrow());
        assertNotEquals(expiredToken, second.token());
    }

    private User testUser() {
        return githubUsers.registerOrUpdate(
                new GithubProfile(testGithubId(), "autoreview-test", null, null));
    }

    private long testGithubId() {
        return 8_000_000_000_000_000_000L
                + (UUID.randomUUID().getLeastSignificantBits() & 0x0000FFFFFFFFFFFFL);
    }
}
