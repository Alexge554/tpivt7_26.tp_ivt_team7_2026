package ru.ssau.autoreview.controller;

import java.util.Set;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import ru.ssau.autoreview.entity.enums.RuleCategory;
import ru.ssau.autoreview.security.SessionPrincipal;
import ru.ssau.autoreview.service.CheckSettingsService;

@RestController
@RequestMapping("/api/v1/projects/{id}/check-settings")
@RequiredArgsConstructor
public class CheckSettingsController {
    private final CheckSettingsService settings;

    public record Selection(@NotEmpty(message = "Выберите хотя бы одну категорию")
                            Set<@NotNull RuleCategory> categories) {}

    @GetMapping
    @Operation(summary = "Категории проверки, текущий выбор и настройки для запуска")
    public ResponseEntity<CheckSettingsService.Response> get(@PathVariable UUID id,
            @AuthenticationPrincipal SessionPrincipal principal) {
        return response(settings.get(id, principal.userId()));
    }

    @PutMapping
    @Operation(summary = "Сохранить выбор категорий проверки своего проекта")
    public ResponseEntity<CheckSettingsService.Response> save(@PathVariable UUID id,
            @AuthenticationPrincipal SessionPrincipal principal, @Valid @RequestBody Selection selection) {
        return response(settings.save(id, principal.userId(), selection.categories()));
    }

    private ResponseEntity<CheckSettingsService.Response> response(CheckSettingsService.Response body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    @ExceptionHandler({org.springframework.dao.DataAccessResourceFailureException.class,
            org.springframework.transaction.CannotCreateTransactionException.class})
    ResponseEntity<?> storageUnavailable(Exception exception) {
        return ResponseEntity.status(503).cacheControl(CacheControl.noStore()).body(ApiErrors.body(
                "storage_unavailable", "Не удалось получить или сохранить настройки. Повторите попытку позже.",
                java.util.Map.of()));
    }
}
