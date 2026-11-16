package ru.ssau.autoreview.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.ssau.autoreview.dto.github.RepositoryList;
import ru.ssau.autoreview.security.SessionPrincipal;
import ru.ssau.autoreview.service.GithubRepositoryService;

@Tag(name = "GitHub", description = "Репозитории для привязки к проекту")
@RestController
@RequestMapping("/api/v1/github/repositories")
@RequiredArgsConstructor
public class GithubRepositoryController {
    private final GithubRepositoryService repositories;

    @Operation(summary = "Доступные репозитории",
            description = "Репозитории, в которые установлен GitHub App авторевьюера и к которым у пользователя есть доступ. "
                    + "install_url — ссылка «Подключить ещё».")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Список репозиториев (может быть пустым)"),
            @ApiResponse(responseCode = "401", description = "Нет сессии (auth_required)"),
            @ApiResponse(responseCode = "502", description = "GitHub не отвечает или App не настроен (github_unavailable)")
    })
    @GetMapping
    public ResponseEntity<RepositoryList> list(@AuthenticationPrincipal SessionPrincipal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(repositories.available(principal.userId()));
    }
}
