package ru.ssau.autoreview.dto.auth;

public record GithubProfile(
        Long githubId,
        String login,
        String name,
        String avatarUrl
) {
}
