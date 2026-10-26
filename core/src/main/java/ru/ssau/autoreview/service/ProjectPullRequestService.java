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
}
