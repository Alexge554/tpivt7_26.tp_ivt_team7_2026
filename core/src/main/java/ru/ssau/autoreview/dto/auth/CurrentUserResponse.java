package ru.ssau.autoreview.dto.auth;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record CurrentUserResponse(
        UUID id,
        String login,
        String name,

        @JsonProperty("avatar_url")
        String avatarUrl
) {
}
