package ru.ssau.autoreview.service;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import ru.ssau.autoreview.dto.github.PullRequestList;
import ru.ssau.autoreview.github.GithubPullRequestClient;

@Service
@RequiredArgsConstructor
public class ProjectPullRequestService {
    private final ProjectAccessService access;
    private final GithubPullRequestClient github;

    public PullRequestList list(UUID projectId, UUID userId, String query) {
        // Finish the DB transaction before any potentially slow GitHub request.
        return github.list(access.ownedRepository(projectId, userId), query);
    }

    public ru.ssau.autoreview.dto.github.PullRequestFiles files(UUID projectId, UUID userId, int number) {
        return github.files(access.ownedRepository(projectId, userId), number);
    }

    public ru.ssau.autoreview.dto.github.PullRequestSource source(UUID projectId, UUID userId, int number,
            String headSha, String path) {
        return github.source(access.ownedRepository(projectId, userId), number, headSha, path);
    }

    public ru.ssau.autoreview.dto.github.PullRequestSource source(UUID projectId, UUID userId, int number,
            String headSha, String path, UUID snapshotId) {
        return github.source(access.ownedRepository(projectId, userId), number, headSha, path, snapshotId);
    }
}
