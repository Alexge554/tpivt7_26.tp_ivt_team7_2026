package ru.ssau.autoreview.service;

import jakarta.persistence.EntityNotFoundException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import ru.ssau.autoreview.dto.analysis.AnalysisReport;
import ru.ssau.autoreview.dto.analysis.AnalysisReport.*;
import ru.ssau.autoreview.entity.Analysis;
import ru.ssau.autoreview.entity.Feedback;
import ru.ssau.autoreview.entity.enums.SuppressionReason;
import ru.ssau.autoreview.entity.Finding;
import ru.ssau.autoreview.entity.enums.AnalysisStatus;
import ru.ssau.autoreview.entity.enums.CheckType;
import ru.ssau.autoreview.entity.enums.RuleCategory;
import ru.ssau.autoreview.entity.enums.Severity;
import ru.ssau.autoreview.repository.AnalysisRepository;
import ru.ssau.autoreview.repository.FeedbackRepository;
import ru.ssau.autoreview.repository.FindingRepository;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AnalysisReportService {
    private static final BigDecimal DEFAULT_CONFIDENCE = new BigDecimal("0.60");
    private static final Sort FILE_ORDER = Sort.by("file.path", "lineStart", "columnStart", "id");
    private static final Sort SEVERITY_ORDER = Sort.by("severityRank").and(FILE_ORDER);
    private final AnalysisRepository analyses;
    private final FindingRepository findings;
    private final FeedbackRepository feedback;
    private final AnalysisSourceStorage sources;

    public enum FindingOrder { severity, file }
    public record Filters(List<Severity> severity, RuleCategory category, String ruleId,
            String path, boolean includeSuppressed, FindingOrder sort, int page, int pageSize, boolean includeLowConfidence) {
        public Filters(List<Severity> severity, RuleCategory category, String ruleId, String path,
                boolean includeSuppressed, FindingOrder sort, int page, int pageSize) {
            this(severity, category, ruleId, path, includeSuppressed, sort, page, pageSize, false);
        }
    }
    public record Download(String filename, AnalysisReport report) {}

    public Status status(UUID id, UUID owner) {
        return status(ownedAnalysis(id, owner));
    }

    public FindingsPage findings(UUID id, UUID owner, Filters filters) {
        var analysis = ownedAnalysis(id, owner);
        requireCompleted(analysis);
        if (filters.page() < 1 || filters.pageSize() < 1 || filters.pageSize() > 100) {
            throw new IllegalArgumentException("Некорректная пагинация");
        }
        Set<Severity> severities = filters.severity().isEmpty()
                ? EnumSet.allOf(Severity.class) : EnumSet.copyOf(filters.severity());
        // Замечания, которые LLM сочла ложными (уверенность ниже порога), скрыты, но их можно показать.
        var confidence = filters.includeLowConfidence() ? BigDecimal.ZERO : threshold(analysis);
        var pageable = PageRequest.of(filters.page() - 1, filters.pageSize(),
                filters.sort() == FindingOrder.file ? FILE_ORDER : SEVERITY_ORDER);
        if (pageable.getOffset() > Integer.MAX_VALUE) {
            long total = findings.countReport(id, confidence, filters.includeSuppressed(), severities,
                    filters.category(), filters.ruleId(), filters.path());
            return new FindingsPage(List.of(), total, filters.page(), filters.pageSize());
        }
        var page = findings.searchReport(id, confidence, filters.includeSuppressed(), severities,
                filters.category(), filters.ruleId(), filters.path(), pageable);
        return new FindingsPage(items(page.getContent(), page.isEmpty() ? List.of()
                : feedback.findAllByFinding_IdIn(page.getContent().stream().map(Finding::getId).toList())),
                page.getTotalElements(), filters.page(), filters.pageSize());
    }

    public FindingCard finding(UUID id, UUID owner) {
        Instant now = Instant.now();
        var finding = findings.findByIdAndAnalysis_Owner_IdAndAnalysis_ExpiresAtAfter(id, owner, now)
                .orElseThrow(EntityNotFoundException::new);
        requireCompleted(finding.getAnalysis());
        return new FindingCard(item(finding, feedback.findByFinding_Id(id).orElse(null)), code(finding, now));
    }

    public Download download(UUID id, UUID owner) {
        var analysis = ownedAnalysis(id, owner);
        requireCompleted(analysis);
        var status = status(analysis);
        var report = new AnalysisReport(status, items(findings.findAllByAnalysis_Id(id, SEVERITY_ORDER),
                feedback.findAllByFinding_Analysis_Id(id)));
        String name = status.project() == null ? "analysis" : status.project().name();
        name = name.replaceAll("[^\\p{L}\\p{N}_.-]+", "-").replaceAll("^[.\\-]+|[.\\-]+$", "");
        if (name.isEmpty()) name = "analysis";
        String pr = analysis.getPrNumber() == null ? "" : "-pr" + analysis.getPrNumber();
        return new Download("report-" + name + pr + "-" + analysis.getCreatedAt().atOffset(ZoneOffset.UTC).toLocalDate()
                + ".json", report);
    }

    private Analysis ownedAnalysis(UUID id, UUID owner) {
        return analyses.findByIdAndOwner_IdAndExpiresAtAfter(id, owner, Instant.now())
                .orElseThrow(EntityNotFoundException::new);
    }

    private static void requireCompleted(Analysis analysis) {
        if (analysis.getStatus() != AnalysisStatus.completed) throw new ResponseStatusException(HttpStatus.CONFLICT);
    }

    private static BigDecimal threshold(Analysis analysis) {
        if (analysis.getSettings().get("llm") instanceof Map<?, ?> llm
                && llm.get("min_confidence") instanceof Number number) {
            try {
                var value = new BigDecimal(number.toString());
                if (value.signum() >= 0 && value.compareTo(BigDecimal.ONE) <= 0) return value;
            } catch (NumberFormatException ignored) {
                // Legacy JSON may contain invalid settings.
            }
        }
        return DEFAULT_CONFIDENCE;
    }

    private static List<Item> items(List<Finding> rows, List<Feedback> marks) {
        var byFinding = marks.stream().collect(Collectors.toMap(mark -> mark.getFinding().getId(), Function.identity()));
        return rows.stream().map(row -> item(row, byFinding.get(row.getId()))).toList();
    }

    private static Item item(Finding f, Feedback mark) {
        var rule = f.getRule();
        return new Item(f.getId(), rule.getId(), rule.getCheckType(), rule.getCategory(), f.getSeverity(), f.getConfidence(),
                f.getVerified(), f.getFile().getPath(), f.getLineStart(), f.getLineEnd(), f.getSnippet(), f.getMessage(),
                f.getRecommendation(), f.getSuggestedFix(), f.isSuppressed(),
                mark == null ? null : FeedbackService.mark(mark),
                f.getComplexity(), f.getColumnStart() == 0 ? null : f.getColumnStart(),
                f.isSuppressed() ? (f.getSuppressionReason() == null ? SuppressionReason.comment : f.getSuppressionReason()) : null,
                f.isFoundAgain());
    }

    private Code code(Finding finding, Instant now) {
        var analysis = finding.getAnalysis();
        Instant finished = analysis.getFinishedAt() == null ? analysis.getCreatedAt() : analysis.getFinishedAt();
        if (analysis.getCodeDeletedAt() != null || !now.isBefore(finished.plus(7, ChronoUnit.DAYS))) return null;
        String source = sources.read(finding.getFile());
        if (source == null) return null;
        var lines = source.lines().toList();
        if (finding.getLineStart() < 1 || finding.getLineEnd() < finding.getLineStart()
                || finding.getLineEnd() > lines.size()) return null;
        int start = Math.max(1, finding.getLineStart() - 5);
        int end = (int) Math.min(lines.size(), finding.getLineEnd() + 5L);
        return new Code(start, List.copyOf(lines.subList(start - 1, end)));
    }

    private static Status status(Analysis analysis) {
        var p = analysis.getProject();
        String repo = analysis.getRepoFullName();
        var project = p == null ? null : new Project(p.getId(), p.getName(), repo == null ? p.getRepoFullName() : repo);
        Integer number = analysis.getPrNumber();
        var pr = number == null ? null : new PullRequest(number,
                analysis.getPrTitle() == null ? "PR #" + number : analysis.getPrTitle(),
                repo == null ? null : "https://github.com/" + repo + "/pull/" + number, analysis.getHeadSha());
        var error = analysis.getErrorCode() == null ? null
                : new AnalysisReport.Error(analysis.getErrorCode(), analysis.getErrorMessage(), Map.of());
        return new Status(analysis.getId(), project == null ? null : project.id(), project, pr,
                analysis.getSource(), analysis.getStatus(),
                analysis.isLlmEnabled() ? List.of(CheckType.STATIC, CheckType.LLM) : List.of(CheckType.STATIC),
                new Progress(analysis.getStage(), analysis.getFilesTotal(), analysis.getFilesDone()),
                analysis.getCreatedAt(), analysis.getStartedAt(), analysis.getFinishedAt(),
                analysis.getStatus() == AnalysisStatus.completed ? summary(analysis) : null, true, error);
    }

    private static Map<String, Object> summary(Analysis analysis) {
        var summary = new LinkedHashMap<>(analysis.getSummary());
        summary.putIfAbsent("files_analyzed", analysis.getFilesDone());
        summary.putIfAbsent("files_skipped", List.of());
        summary.putIfAbsent("findings_total", 0);
        summary.put("by_severity", counters(Severity.values(), summary.get("by_severity")));
        summary.put("by_category", counters(RuleCategory.values(), summary.get("by_category")));
        summary.putIfAbsent("rules_disabled", List.of());
        summary.putIfAbsent("rules_not_run_llm", List.of());
        summary.putIfAbsent("duration_sec", analysis.getStartedAt() == null || analysis.getFinishedAt() == null ? 0L
                : Math.max(0L, Duration.between(analysis.getStartedAt(), analysis.getFinishedAt()).toSeconds()));
        return Collections.unmodifiableMap(summary);
    }

    private static Map<String, Object> counters(Enum<?>[] values, Object saved) {
        var result = new LinkedHashMap<String, Object>();
        for (var value : values) {
            Object n = saved instanceof Map<?, ?> map ? map.get(value.name()) : null;
            result.put(value.name(), n instanceof Number ? n : 0);
        }
        return result;
    }
}
