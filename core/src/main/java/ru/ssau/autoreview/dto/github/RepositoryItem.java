package ru.ssau.autoreview.dto.github;

import com.fasterxml.jackson.annotation.JsonProperty;

public record RepositoryItem(
        @JsonProperty("full_name") String fullName,
        @JsonProperty("private") boolean privateRepository) {}
