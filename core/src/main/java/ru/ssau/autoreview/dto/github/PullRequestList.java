package ru.ssau.autoreview.dto.github;

import java.util.List;

public record PullRequestList(List<PullRequestItem> items, int total) {
    public PullRequestList(List<PullRequestItem> items) {
        this(List.copyOf(items), items.size());
    }
}
