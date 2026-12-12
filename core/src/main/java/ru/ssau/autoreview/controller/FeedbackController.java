package ru.ssau.autoreview.controller;

import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.ssau.autoreview.dto.analysis.AnalysisReport.Mark;
import ru.ssau.autoreview.dto.feedback.FeedbackRequest;
import ru.ssau.autoreview.dto.feedback.SuppressionList;
import ru.ssau.autoreview.security.SessionPrincipal;
import ru.ssau.autoreview.service.FeedbackService;
import ru.ssau.autoreview.service.SuppressionService;

/** Отметки к замечаниям и подавления проекта (FR-60, FR-61, #114). */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class FeedbackController {
    private final FeedbackService feedback;
    private final SuppressionService suppressions;

    @PostMapping("/findings/{id}/feedback")
    public ResponseEntity<Mark> mark(@PathVariable UUID id, @AuthenticationPrincipal SessionPrincipal principal,
            @Valid @RequestBody FeedbackRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(feedback.mark(id, principal.userId(), request.type(), request.comment()));
    }

    @DeleteMapping("/findings/{id}/feedback")
    public ResponseEntity<Void> unmark(@PathVariable UUID id, @AuthenticationPrincipal SessionPrincipal principal) {
        feedback.unmark(id, principal.userId());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/projects/{id}/suppressions")
    public ResponseEntity<SuppressionList> suppressions(@PathVariable UUID id,
            @AuthenticationPrincipal SessionPrincipal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(suppressions.list(id, principal.userId()));
    }

    @DeleteMapping("/suppressions/{id}")
    public ResponseEntity<Void> restore(@PathVariable UUID id, @AuthenticationPrincipal SessionPrincipal principal) {
        suppressions.restore(id, principal.userId());
        return ResponseEntity.noContent().build();
    }
}
