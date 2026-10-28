package ru.ssau.autoreview.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.ssau.autoreview.security.SessionPrincipal;
import ru.ssau.autoreview.service.ProjectSettingsService;

import java.util.Map;
import java.util.UUID;

@Tag(name = "Настройки проекта", description = "Управление профилем настроек проверок проекта")
@RestController
@RequestMapping("/api/v1/projects/{id}/settings")
@RequiredArgsConstructor
public class ProjectSettingsController {

    private final ProjectSettingsService projectSettingsService;

    @Operation(
            summary = "Получить настройки проверки проекта",
            description = "Возвращает сохраненный профиль настроек проверки (правила, исключения, параметры LLM) для указанного проекта текущего пользователя."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Настройки проверки успешно получены"),
            @ApiResponse(responseCode = "401", description = "Требуется авторизация"),
            @ApiResponse(responseCode = "404", description = "Проект не найден или принадлежит другому пользователю"),
            @ApiResponse(responseCode = "422", description = "Некорректный формат идентификатора проекта (UUID)")
    })
    @GetMapping
    public ResponseEntity<Map<String, Object>> getSettings(
            @Parameter(description = "Идентификатор проекта", required = true)
            @PathVariable UUID id,
            @AuthenticationPrincipal SessionPrincipal principal
    ) {
        Map<String, Object> settings = projectSettingsService.getSettings(id, principal.userId());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(settings);
    }

    @Operation(
            summary = "Сохранить настройки проверки проекта",
            description = "Обновляет профиль настроек проверки для указанного проекта текущего пользователя."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Настройки проверки успешно сохранены"),
            @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
            @ApiResponse(responseCode = "401", description = "Требуется авторизация"),
            @ApiResponse(responseCode = "404", description = "Проект не найден или принадлежит другому пользователю"),
            @ApiResponse(responseCode = "422", description = "Некорректные параметры настроек")
    })
    @PutMapping
    public ResponseEntity<Map<String, Object>> saveSettings(
            @Parameter(description = "Идентификатор проекта", required = true)
            @PathVariable UUID id,
            @AuthenticationPrincipal SessionPrincipal principal,
            @RequestBody Map<String, Object> settings
    ) {
        projectSettingsService.saveSettings(id, principal.userId(), settings);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(projectSettingsService.getSettings(id, principal.userId()));
    }
}
