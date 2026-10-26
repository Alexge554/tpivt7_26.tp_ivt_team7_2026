package ru.ssau.autoreview.controller;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ru.ssau.autoreview.dto.github.PullRequestList;
import ru.ssau.autoreview.security.SessionPrincipal;
import ru.ssau.autoreview.service.ProjectPullRequestService;

@RestController
@RequestMapping("/api/v1/projects/{id}/pull-requests")
@RequiredArgsConstructor
public class ProjectPullRequestController {
    private final ProjectPullRequestService pullRequests;

    @GetMapping
    public ResponseEntity<PullRequestList> list(@PathVariable UUID id,
            @AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam(name = "q", defaultValue = "") String query) {
        if (query.length() > 200) throw new IllegalArgumentException("Поисковый запрос слишком длинный");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(pullRequests.list(id, principal.userId(), query));
    }
}
