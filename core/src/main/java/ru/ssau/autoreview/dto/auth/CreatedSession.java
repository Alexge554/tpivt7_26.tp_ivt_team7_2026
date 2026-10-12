package ru.ssau.autoreview.dto.auth;

import java.time.Instant;

public record CreatedSession(
        String token,
        Instant expiresAt) {
    @Override
    public String toString() {
        return "CreatedSession[token=<hidden>, expiresAt=" + expiresAt + "]";
    }

}
