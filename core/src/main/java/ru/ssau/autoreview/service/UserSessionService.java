package ru.ssau.autoreview.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import ru.ssau.autoreview.dto.auth.CreatedSession;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.entity.UserSession;
import ru.ssau.autoreview.repository.UserRepository;
import ru.ssau.autoreview.repository.UserSessionRepository;
import ru.ssau.autoreview.security.SessionTokenService;

@Service
@RequiredArgsConstructor
public class UserSessionService {

    private static final Duration SESSION_DURATION = Duration.ofDays(14);

    private final UserRepository userRepository;
    private final UserSessionRepository userSessionRepository;
    private final SessionTokenService sessionTokenService;

    @Transactional
    public CreatedSession create(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalStateException(
                        "Невозможно создать сессию: пользователь не найден"));

        String token = sessionTokenService.generateToken();
        String tokenHash = sessionTokenService.hashToken(token);

        Instant createdAt = Instant.now();
        Instant expiresAt = createdAt.plus(SESSION_DURATION);

        UserSession session = new UserSession(
                null,
                user,
                tokenHash,
                createdAt,
                expiresAt,
                null);

        userSessionRepository.save(session);

        return new CreatedSession(token, expiresAt);
    }

    @Transactional(readOnly = true)
    public Optional<UUID> findActiveUserId(String token) {
        if (token == null
                || !token.matches("[0-9a-f]{64}")) {
            return Optional.empty();
        }

        String tokenHash = sessionTokenService.hashToken(token);
        Optional<UserSession> sessionOptional = userSessionRepository.findByTokenHash(tokenHash);

        Instant now = Instant.now();

        return sessionOptional
                .filter(session -> session.getRevokedAt() == null)
                .filter(session -> session.getExpiresAt().isAfter(now))
                .map(session -> session.getUser().getId());

    }

    @Transactional
    public void revoke(String token) {
        if (token == null
                || !token.matches("[0-9a-f]{64}")) {
                    return;
        }

        String tokenHash = sessionTokenService.hashToken(token);

        userSessionRepository.revokeByTokenHash(
            tokenHash,
            Instant.now()
        );

    }
}