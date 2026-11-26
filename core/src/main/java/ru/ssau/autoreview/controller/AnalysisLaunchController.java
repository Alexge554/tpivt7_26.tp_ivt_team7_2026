package ru.ssau.autoreview.controller;

import java.net.URI;
import java.util.UUID;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.ssau.autoreview.dto.analysis.AnalysisReport.Status;
import ru.ssau.autoreview.security.SessionPrincipal;
import ru.ssau.autoreview.service.AnalysisLaunchService;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AnalysisLaunchController {
    private final AnalysisLaunchService launches;

    /** Запуск анализа PR своего проекта: 202, статус queued, {@code Location} — адрес статуса. */
    @PostMapping(value = "/analyses", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Status> start(@RequestBody JsonNode body, @AuthenticationPrincipal SessionPrincipal principal) {
        Status status = launches.start(principal.userId(), body);
        return ResponseEntity.status(HttpStatus.ACCEPTED).cacheControl(CacheControl.noStore())
                .location(URI.create("/api/v1/analyses/" + status.id())).body(status);
    }

    /** Отмена своего анализа. Повторная отмена и отмена завершённого анализа возвращают текущий статус. */
    @PostMapping("/analyses/{id}/cancel")
    public ResponseEntity<Status> cancel(@PathVariable UUID id, @AuthenticationPrincipal SessionPrincipal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(launches.cancel(id, principal.userId()));
    }
}
