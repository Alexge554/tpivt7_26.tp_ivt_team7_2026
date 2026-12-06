package ru.ssau.autoreview.controller;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ru.ssau.autoreview.dto.analysis.AnalysisReport;
import ru.ssau.autoreview.dto.analysis.AnalysisReport.FindingCard;
import ru.ssau.autoreview.dto.analysis.AnalysisReport.FindingsPage;
import ru.ssau.autoreview.dto.analysis.AnalysisReport.Status;
import ru.ssau.autoreview.entity.enums.RuleCategory;
import ru.ssau.autoreview.entity.enums.Severity;
import ru.ssau.autoreview.security.SessionPrincipal;
import ru.ssau.autoreview.service.AnalysisReportService;
import ru.ssau.autoreview.service.AnalysisReportService.Filters;
import ru.ssau.autoreview.service.AnalysisReportService.FindingOrder;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AnalysisReportController {
    private final AnalysisReportService reports;

    @GetMapping("/analyses/{id}")
    public ResponseEntity<Status> status(@PathVariable UUID id, @AuthenticationPrincipal SessionPrincipal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reports.status(id, principal.userId()));
    }

    @GetMapping("/analyses/{id}/findings")
    public ResponseEntity<FindingsPage> findings(@PathVariable UUID id,
            @AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam(required = false) List<Severity> severity,
            @RequestParam(required = false) RuleCategory category,
            @RequestParam(name = "rule_id", required = false) String ruleId,
            @RequestParam(name = "file", defaultValue = "") String path,
            @RequestParam(name = "include_suppressed", defaultValue = "false") boolean includeSuppressed,
            @RequestParam(name = "include_low_confidence", defaultValue = "false") boolean includeLowConfidence,
            @RequestParam(defaultValue = "severity") FindingOrder sort,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(name = "page_size", defaultValue = "50") int pageSize) {
        var filters = new Filters(severity == null ? List.of() : severity, category, ruleId,
                path, includeSuppressed, sort, page, pageSize, includeLowConfidence);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reports.findings(id, principal.userId(), filters));
    }

    @GetMapping("/findings/{id}")
    public ResponseEntity<FindingCard> finding(@PathVariable UUID id, @AuthenticationPrincipal SessionPrincipal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reports.finding(id, principal.userId()));
    }

    @GetMapping(value = "/analyses/{id}/report.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AnalysisReport> download(@PathVariable UUID id, @AuthenticationPrincipal SessionPrincipal principal) {
        var download = reports.download(id, principal.userId());
        var attachment = ContentDisposition.attachment().filename(download.filename(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, attachment.toString()).body(download.report());
    }
}
