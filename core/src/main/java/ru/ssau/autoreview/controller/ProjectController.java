package ru.ssau.autoreview.controller;

import java.net.URI;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ru.ssau.autoreview.dto.project.CreateProjectRequest;
import ru.ssau.autoreview.dto.project.ProjectItem;
import ru.ssau.autoreview.dto.project.ProjectList;
import ru.ssau.autoreview.security.SessionPrincipal;
import ru.ssau.autoreview.service.ProjectService;

@Tag(name = "Проекты", description = "Проекты пользователя, привязанные к репозиториям GitHub")
@RestController
@RequestMapping("/api/v1/projects")
@RequiredArgsConstructor
public class ProjectController {
    private final ProjectService projects;

    @Operation(summary = "Свои проекты",
            description = "Проекты текущего пользователя: недавно проверенные сверху, затем без анализов — новые сверху. "
                    + "q — поиск по подстроке названия без учёта регистра.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Список проектов"),
            @ApiResponse(responseCode = "401", description = "Нет сессии (auth_required)"),
            @ApiResponse(responseCode = "422", description = "page < 1, page_size вне 1–100 или q длиннее 100 символов")
    })
    @GetMapping
    public ResponseEntity<ProjectList> list(@AuthenticationPrincipal SessionPrincipal principal,
            @Parameter(description = "Поиск по названию") @RequestParam(name = "q", defaultValue = "") String query,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "page_size", defaultValue = "50") int pageSize) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.list(principal.userId(), query, page, pageSize));
    }

    @Operation(summary = "Создать проект",
            description = "Привязывает новый проект к репозиторию из GET /github/repositories. Репозиторий потом не меняется.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Проект создан"),
            @ApiResponse(responseCode = "400", description = "Тело не JSON (bad_request)"),
            @ApiResponse(responseCode = "401", description = "Нет сессии (auth_required)"),
            @ApiResponse(responseCode = "403", description = "Нет CSRF-токена (forbidden)"),
            @ApiResponse(responseCode = "409", description = "Название уже занято (conflict) или репозиторий недоступен / без GitHub App (app_not_installed)"),
            @ApiResponse(responseCode = "422", description = "Пустое или длиннее 100 символов название, некорректный репозиторий (validation_error)"),
            @ApiResponse(responseCode = "502", description = "GitHub не отвечает (github_unavailable)")
    })
    @PostMapping
    public ResponseEntity<ProjectItem> create(@AuthenticationPrincipal SessionPrincipal principal,
            @Valid @RequestBody CreateProjectRequest request) {
        ProjectItem created = projects.create(principal.userId(), request);
        return ResponseEntity.created(URI.create("/api/v1/projects/" + created.id()))
                .cacheControl(CacheControl.noStore()).body(created);
    }
}
