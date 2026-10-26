package ru.ssau.autoreview.dto.github;

import java.time.Instant;
import com.fasterxml.jackson.annotation.JsonProperty;

public record PullRequestItem(
        int number, String title, String state,
        @JsonProperty("head_ref") String headRef,
        @JsonProperty("base_ref") String baseRef,
        String author,
        @JsonProperty("updated_at") Instant updatedAt) {}
