package ru.ssau.autoreview.controller;

import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ru.ssau.autoreview.dto.feedback.QualityReport;
import ru.ssau.autoreview.dto.feedback.ReviewRequest;
import ru.ssau.autoreview.security.SessionPrincipal;
import ru.ssau.autoreview.service.QualityAccess;
import ru.ssau.autoreview.service.QualityService;
import ru.ssau.autoreview.service.QualityService.Period;
import ru.ssau.autoreview.service.QualityService.QueueFilter;

/**
 * Статистика обратной связи и очередь разбора для команды (#121). Все маршруты, кроме {@code /quality/access},
 * доступны только логинам из {@code autoreview.quality.team-logins}; остальным — 404.
 */
@RestController
@RequestMapping("/api/v1/quality")
@RequiredArgsConstructor
public class QualityController {
    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final QualityAccess access;
    private final QualityService quality;

    @GetMapping("/access")
    public ResponseEntity<QualityReport.Access> access(@AuthenticationPrincipal SessionPrincipal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new QualityReport.Access(access.allowed(principal.userId())));
    }

    @GetMapping("/rules")
    public ResponseEntity<QualityReport.Rules> rules(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        access.require(principal.userId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(quality.rules(Period.of(from, to)));
    }

    @GetMapping("/rules/{ruleId}/trend")
    public ResponseEntity<QualityReport.Trend> trend(@PathVariable String ruleId,
            @AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        access.require(principal.userId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(quality.trend(ruleId, Period.of(from, to)));
    }

    @GetMapping("/llm-threshold")
    public ResponseEntity<QualityReport.Threshold> threshold(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        access.require(principal.userId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(quality.threshold(Period.of(from, to)));
    }

    @GetMapping("/feedback")
    public ResponseEntity<QualityReport.Queue> queue(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam(required = false) String type,
            @RequestParam(name = "rule_id", required = false) String ruleId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(name = "page_size", defaultValue = "50") int pageSize) {
        access.require(principal.userId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(quality.queue(new QueueFilter(type, ruleId, status, page, pageSize), Period.of(from, to)));
    }

    @PutMapping("/feedback/{id}/review")
    public ResponseEntity<QualityReport.Review> review(@PathVariable UUID id,
            @AuthenticationPrincipal SessionPrincipal principal, @Valid @RequestBody ReviewRequest request) {
        access.require(principal.userId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(quality.review(id, principal.userId(), request.status(), request.issue_url()));
    }

    @DeleteMapping("/feedback/{id}/review")
    public ResponseEntity<Void> reopen(@PathVariable UUID id, @AuthenticationPrincipal SessionPrincipal principal) {
        access.require(principal.userId());
        quality.reopen(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/export/rules.csv")
    public ResponseEntity<String> rulesCsv(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        access.require(principal.userId());
        var report = quality.rules(Period.of(from, to));
        return csv("quality-rules-" + report.from() + "-" + report.to() + ".csv", quality.rulesCsv(report));
    }

    /** Все отметки по фильтрам очереди, без постраничного вывода (до 10 000 строк). */
    @GetMapping("/export/feedback.csv")
    public ResponseEntity<String> feedbackCsv(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam(required = false) String type,
            @RequestParam(name = "rule_id", required = false) String ruleId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        access.require(principal.userId());
        var period = Period.of(from, to);
        var all = new java.util.ArrayList<QualityReport.QueueItem>();
        long total = 0;
        for (int page = 1; page <= 100; page++) {
            var chunk = quality.queue(new QueueFilter(type == null ? "all" : type, ruleId, status == null ? "all" : status,
                    page, 100), period);
            all.addAll(chunk.items());
            total = chunk.total();
            if (all.size() >= total || chunk.items().isEmpty()) break;
        }
        var queue = new QualityReport.Queue(all, total, 1, all.size());
        return csv("quality-feedback-" + period.from() + "-" + period.to() + ".csv", quality.queueCsv(queue));
    }

    private static ResponseEntity<String> csv(String name, String body) {
        var attachment = ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION, attachment.toString()).body(body);
    }
}
