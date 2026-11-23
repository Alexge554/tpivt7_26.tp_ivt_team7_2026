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

    @GetMapping("/{number}/files")
    public ResponseEntity<ru.ssau.autoreview.dto.github.PullRequestFiles> files(@PathVariable UUID id,
            @PathVariable int number, @AuthenticationPrincipal SessionPrincipal principal) {
        if (number <= 0) throw new IllegalArgumentException("Номер PR должен быть положительным");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(pullRequests.files(id, principal.userId(), number));
    }

    @GetMapping("/{number}/files/source")
    public ResponseEntity<ru.ssau.autoreview.dto.github.PullRequestSource> source(@PathVariable UUID id,
            @PathVariable int number, @RequestParam("head_sha") String headSha, @RequestParam String path,
            @RequestParam(name = "snapshot_id", required = false) UUID snapshotId,
            @AuthenticationPrincipal SessionPrincipal principal) {
        if (number <= 0 || path.isBlank() || path.length() > 4096 || !headSha.matches("[0-9a-f]{40}"))
            throw new IllegalArgumentException("Некорректный номер PR, путь или head_sha");
        var source = snapshotId == null
                ? pullRequests.source(id, principal.userId(), number, headSha, path)
                : pullRequests.source(id, principal.userId(), number, headSha, path, snapshotId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(source);
    }

    @GetMapping
    public ResponseEntity<PullRequestList> list(@PathVariable UUID id,
            @AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam(name = "q", defaultValue = "") String query) {
        if (query.length() > 200) throw new IllegalArgumentException("Поисковый запрос слишком длинный");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(pullRequests.list(id, principal.userId(), query));
    }
}
