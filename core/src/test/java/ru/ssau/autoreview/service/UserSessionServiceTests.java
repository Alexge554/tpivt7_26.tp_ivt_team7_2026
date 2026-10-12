package ru.ssau.autoreview.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import ru.ssau.autoreview.dto.auth.CreatedSession;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.entity.UserSession;
import ru.ssau.autoreview.repository.UserRepository;
import ru.ssau.autoreview.repository.UserSessionRepository;
import ru.ssau.autoreview.security.SessionTokenService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserSessionServiceTests {

    private final SessionTokenService tokens = new SessionTokenService();
    private UserRepository users;
    private UserSessionRepository sessions;
    private UserSessionService service;
    private User user;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        sessions = mock(UserSessionRepository.class);
        service = new UserSessionService(users, sessions, tokens);
        user = new User(UUID.randomUUID(), 42L, "developer", null, null,
                Instant.EPOCH, null);
    }

    @Test
    void createsFourteenDaySessionAndPersistsOnlyTokenHash() {
        when(users.findById(user.getId())).thenReturn(Optional.of(user));
        Instant before = Instant.now();

        CreatedSession created = service.create(user.getId());

        ArgumentCaptor<UserSession> captor = ArgumentCaptor.forClass(UserSession.class);
        verify(sessions).save(captor.capture());
        UserSession saved = captor.getValue();
        assertSame(user, saved.getUser());
        assertNull(saved.getId());
        assertNull(saved.getRevokedAt());
        assertTrue(created.token().matches("[0-9a-f]{64}"));
        assertEquals(tokens.hashToken(created.token()), saved.getTokenHash());
        assertNotEquals(created.token(), saved.getTokenHash());
        assertEquals(Duration.ofDays(14),
                Duration.between(saved.getCreatedAt(), saved.getExpiresAt()));
        assertEquals(saved.getExpiresAt(), created.expiresAt());
        assertFalse(saved.getCreatedAt().isBefore(before));
        assertFalse(saved.getCreatedAt().isAfter(Instant.now()));
        assertFalse(created.toString().contains(created.token()));
    }

    @Test
    void refusesToCreateSessionForMissingUser() {
        UUID missingId = UUID.randomUUID();
        when(users.findById(missingId)).thenReturn(Optional.empty());

        assertThrows(IllegalStateException.class, () -> service.create(missingId));

        verifyNoInteractions(sessions);
    }

    @Test
    void returnsUserForActiveSession() {
        String token = "a".repeat(64);
        when(sessions.findByTokenHash(tokens.hashToken(token))).thenReturn(
                Optional.of(session(token, Instant.now().plusSeconds(3600), null)));

        assertEquals(Optional.of(user.getId()), service.findActiveUserId(token));
    }

    @Test
    void rejectsRevokedSessionEvenBeforeExpiry() {
        String token = "b".repeat(64);
        when(sessions.findByTokenHash(tokens.hashToken(token))).thenReturn(
                Optional.of(session(token, Instant.now().plusSeconds(3600), Instant.now())));

        assertTrue(service.findActiveUserId(token).isEmpty());
    }

    @Test
    void rejectsExpiredSessionEvenWithoutRevocation() {
        String token = "c".repeat(64);
        when(sessions.findByTokenHash(tokens.hashToken(token))).thenReturn(
                Optional.of(session(token, Instant.EPOCH, null)));

        assertTrue(service.findActiveUserId(token).isEmpty());
    }

    @Test
    void rejectsUnknownToken() {
        String token = "d".repeat(64);
        when(sessions.findByTokenHash(tokens.hashToken(token))).thenReturn(Optional.empty());

        assertTrue(service.findActiveUserId(token).isEmpty());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "invalid", "   ",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA" })
    void malformedTokensNeverReachDatabase(String token) {
        assertTrue(service.findActiveUserId(token).isEmpty());
        service.revoke(token);

        verifyNoInteractions(sessions);
    }

    @Test
    void revocationPassesHashAndCurrentTimeToRepository() {
        String token = "e".repeat(64);
        Instant before = Instant.now();

        service.revoke(token);

        ArgumentCaptor<Instant> captor = ArgumentCaptor.forClass(Instant.class);
        verify(sessions).revokeByTokenHash(eq(tokens.hashToken(token)), captor.capture());
        assertFalse(captor.getValue().isBefore(before));
        assertFalse(captor.getValue().isAfter(Instant.now()));
    }

    @Test
    void sha256MatchesKnownVector() {
        assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
                tokens.hashToken("hello"));
    }

    private UserSession session(String token, Instant expiresAt, Instant revokedAt) {
        return new UserSession(UUID.randomUUID(), user, tokens.hashToken(token),
                Instant.EPOCH, expiresAt, revokedAt);
    }
}
