package ru.ssau.autoreview.dto.feedback;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import ru.ssau.autoreview.entity.enums.ReviewStatus;
import ru.ssau.autoreview.entity.enums.RuleCategory;

/** Ответы API страницы «Качество правил» (#121). */
public final class QualityReport {
    private QualityReport() {}

    public record Access(boolean allowed) {}

    /**
     * Счётчики за период. {@code false_positive_rate} = ложные / (ложные + исправленные), null без отметок.
     * {@code llm_agreement} — доля отметок на проверенных LLM замечаниях, где модель и пользователь сошлись
     * (подтверждено и исправлено, отклонено и ложное); null, если таких отметок нет.
     */
    public record Counts(long findings, long false_positive, long fixed, Double false_positive_rate,
            Llm llm, Double llm_agreement, long unreviewed) {}

    public record Llm(long confirmed_and_fixed, long rejected_and_false_positive,
            long confirmed_but_false_positive, long rejected_but_fixed) {}

    public record RuleRow(String rule_id, String title, RuleCategory category, long findings, long false_positive,
            long fixed, Double false_positive_rate, Llm llm, Double llm_agreement, long unreviewed) {}

    public record Rules(LocalDate from, LocalDate to, Counts totals, List<RuleRow> items) {}

    public record Bucket(String key, long findings, long false_positive, long fixed, Double false_positive_rate) {}

    public record Trend(String rule_id, LocalDate from, LocalDate to, List<Bucket> by_week, List<Bucket> by_version) {}

    public record Review(ReviewStatus status, String issue_url, String reviewer, Instant reviewed_at) {}

    public record QueueItem(UUID id, String type, String comment, Instant created_at, Instant updated_at,
            UUID finding_id, String rule_id, String severity, Boolean verified, BigDecimal confidence, String file,
            int line_start, String snippet, UUID analysis_id, String repo, Integer pr_number, String version,
            Review review) {}

    public record Queue(List<QueueItem> items, long total, int page, int page_size) {}

    /**
     * Что сделал бы порог уверенности LLM с отмеченными замечаниями: {@code false_positive_hidden} — ложные,
     * которые порог скрыл бы, {@code fixed_lost} — исправленные (настоящие), которые пользователь бы не увидел.
     */
    public record ThresholdRow(BigDecimal threshold, boolean current, long false_positive_hidden, long fixed_lost,
            Double false_positive_hidden_share, Double fixed_lost_share) {}

    public record Threshold(LocalDate from, LocalDate to, long false_positive, long fixed, List<ThresholdRow> items) {}
}
