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
     * {@code llm_agreement} — доля отметок на замечаниях, по которым модель ответила, где модель и пользователь
     * сошлись (подтвердила и исправлено, отклонила и ложное); null, если таких отметок нет.
     */
    public record Counts(long findings, long false_positive, long fixed, Double false_positive_rate,
            Llm llm, Double llm_agreement, long unreviewed) {}

    /**
     * Отметки по решению модели. Подтвердила — ответила с уверенностью не ниже 0.6, отклонила — ниже 0.6.
     * {@code no_answer} — отметки на замечаниях, по которым модель не ответила; в согласие не входят.
     */
    public record Llm(long confirmed_and_fixed, long rejected_and_false_positive,
            long confirmed_but_false_positive, long rejected_but_fixed, long no_answer) {}

    public record RuleRow(String rule_id, String title, RuleCategory category, long findings, long false_positive,
            long fixed, Double false_positive_rate, Llm llm, Double llm_agreement, long unreviewed) {}

    public record Rules(LocalDate from, LocalDate to, Counts totals, List<RuleRow> items) {}

    public record Bucket(String key, long findings, long false_positive, long fixed, Double false_positive_rate) {}

    public record Trend(String rule_id, LocalDate from, LocalDate to, List<Bucket> by_week, List<Bucket> by_version) {}

    public record Review(ReviewStatus status, String issue_url, String reviewer, Instant reviewed_at) {}

    public record QueueItem(UUID id, String type, String comment, Instant created_at, Instant updated_at,
            UUID finding_id, String rule_id, String severity, Boolean verified, BigDecimal confidence, String file,
            int line_start, String snippet, UUID analysis_id, String repo, Integer pr_number, String version,
            Review review, String llm_decision, BigDecimal llm_confidence) {}

    public record Queue(List<QueueItem> items, long total, int page, int page_size) {}

    /**
     * Что сделал бы порог уверенности LLM с отмеченными замечаниями: {@code false_positive_hidden} — ложные,
     * которые порог скрыл бы, {@code fixed_lost} — исправленные (настоящие), которые пользователь бы не увидел.
     */
    public record ThresholdRow(BigDecimal threshold, boolean current, long false_positive_hidden, long fixed_lost,
            Double false_positive_hidden_share, Double fixed_lost_share) {}

    /** {@code no_answer} — отметки на замечаниях без ответа модели, исключённые из расчёта. */
    public record Threshold(LocalDate from, LocalDate to, long false_positive, long fixed, long no_answer,
            List<ThresholdRow> items) {}
}
