package ru.ssau.autoreview.dto.analysis;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import ru.ssau.autoreview.entity.enums.AnalysisSource;
import ru.ssau.autoreview.entity.enums.AnalysisStage;
import ru.ssau.autoreview.entity.enums.AnalysisStatus;
import ru.ssau.autoreview.entity.enums.CheckType;
import ru.ssau.autoreview.entity.enums.FeedbackType;
import ru.ssau.autoreview.entity.enums.FixCheck;
import ru.ssau.autoreview.entity.enums.SuppressionReason;
import ru.ssau.autoreview.entity.enums.RuleCategory;
import ru.ssau.autoreview.entity.enums.Severity;

@JsonInclude(JsonInclude.Include.ALWAYS)
public record AnalysisReport(Status analysis, List<Item> findings) {
    public record Status(UUID id, UUID project_id, Project project, PullRequest pull_request,
            AnalysisSource source, AnalysisStatus status, List<CheckType> check_types, Progress progress,
            Instant created_at, Instant started_at, Instant finished_at, Map<String, Object> summary,
            boolean is_owner, @JsonInclude(JsonInclude.Include.NON_NULL) Error error) {}
    public record Project(UUID id, String name, String repo_full_name) {}
    public record PullRequest(int number, String title, String url, String head_sha) {}
    public record Progress(AnalysisStage stage, int files_total, int files_done) {}
    public record Error(String code, String message, Map<String, Object> details) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Item(UUID id, String rule_id, CheckType check_type, RuleCategory category, Severity severity,
            BigDecimal confidence, Boolean verified, String file, int line_start, int line_end, String snippet,
            String message, String recommendation, String suggested_fix, boolean suppressed, Mark feedback,
            @JsonInclude(JsonInclude.Include.NON_NULL) Integer complexity,
            @JsonInclude(JsonInclude.Include.NON_NULL) Integer column_start,
            @JsonInclude(JsonInclude.Include.NON_NULL) SuppressionReason suppression_reason, boolean found_again) {}
    /** Отметка к замечанию; {@code fix_status} — результат проверки «Исправлено» при следующем анализе PR. */
    public record Mark(FeedbackType type, String comment, Instant updated_at,
            @JsonInclude(JsonInclude.Include.NON_NULL) FixCheck fix_status) {}
    public record FindingsPage(List<Item> items, long total, int page, int page_size) {}
    public record FindingCard(@JsonUnwrapped Item item, @JsonInclude(JsonInclude.Include.ALWAYS) Code code) {}
    public record Code(int start_line, List<String> lines) {}
}
