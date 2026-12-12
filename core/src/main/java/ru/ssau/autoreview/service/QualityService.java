package ru.ssau.autoreview.service;

import jakarta.persistence.EntityNotFoundException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.ssau.autoreview.dto.feedback.QualityReport.Bucket;
import ru.ssau.autoreview.dto.feedback.QualityReport.Counts;
import ru.ssau.autoreview.dto.feedback.QualityReport.Llm;
import ru.ssau.autoreview.dto.feedback.QualityReport.Queue;
import ru.ssau.autoreview.dto.feedback.QualityReport.QueueItem;
import ru.ssau.autoreview.dto.feedback.QualityReport.Review;
import ru.ssau.autoreview.dto.feedback.QualityReport.RuleRow;
import ru.ssau.autoreview.dto.feedback.QualityReport.Rules;
import ru.ssau.autoreview.dto.feedback.QualityReport.Trend;
import ru.ssau.autoreview.entity.FeedbackReview;
import ru.ssau.autoreview.entity.enums.FeedbackType;
import ru.ssau.autoreview.entity.enums.ReviewStatus;
import ru.ssau.autoreview.entity.enums.RuleCategory;
import ru.ssau.autoreview.repository.FeedbackReviewRepository;
import ru.ssau.autoreview.repository.RuleRepository;
import ru.ssau.autoreview.repository.UserRepository;

/**
 * Статистика обратной связи и очередь разбора для команды (#121, регламент #120). Период — даты UTC
 * включительно, по умолчанию последние 90 дней (срок хранения анализа). Доступ проверяет {@link QualityAccess}.
 */
@Service
@RequiredArgsConstructor
public class QualityService {
    static final int MAX_DAYS = 366;
    static final int DEFAULT_DAYS = 90;
    /** Число счётчиков в {@code FeedbackReviewRepository.COUNTS}. */
    static final int COUNTERS = 9;

    private final FeedbackReviewRepository repository;
    private final RuleRepository rules;
    private final UserRepository users;

    /** Период [from, to] в датах UTC. */
    public record Period(LocalDate from, LocalDate to) {
        public static Period of(LocalDate from, LocalDate to) {
            LocalDate end = to == null ? LocalDate.now(ZoneOffset.UTC) : to;
            LocalDate start = from == null ? end.minusDays(DEFAULT_DAYS - 1L) : from;
            if (start.isAfter(end) || ChronoUnit.DAYS.between(start, end) >= MAX_DAYS) {
                throw new IllegalArgumentException("period");
            }
            return new Period(start, end);
        }

        Instant start() {
            return from.atStartOfDay(ZoneOffset.UTC).toInstant();
        }

        Instant end() {
            return to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        }
    }

    /** Фильтры очереди: тип отметки ({@code all}), правило, статус разбора ({@code new}, {@code all} или решение). */
    public record QueueFilter(String type, String ruleId, String status, int page, int pageSize) {
        public QueueFilter {
            type = type == null || type.isBlank() ? FeedbackType.false_positive.name() : type.strip();
            if (!type.equals("all")) FeedbackType.valueOf(type);
            ruleId = ruleId == null ? "" : ruleId.strip().toUpperCase(Locale.ROOT);
            status = status == null || status.isBlank() ? "new" : status.strip();
            if (!status.equals("all") && !status.equals("new")) ReviewStatus.valueOf(status);
            if (page < 1 || pageSize < 1 || pageSize > 100) throw new IllegalArgumentException("page");
        }
    }

    @Transactional(readOnly = true)
    public Rules rules(Period period) {
        var items = new ArrayList<RuleRow>();
        long[] totals = new long[COUNTERS];
        for (Object[] row : repository.ruleStats(period.start(), period.end())) {
            long[] counts = counts(row, 3);
            for (int i = 0; i < totals.length; i++) totals[i] += counts[i];
            var llm = llm(counts);
            items.add(new RuleRow((String) row[0], (String) row[1], RuleCategory.valueOf((String) row[2]), counts[0],
                    counts[1], counts[2], rate(counts[1], counts[2]), llm, agreement(llm), counts[7]));
        }
        var llm = llm(totals);
        var summary = new Counts(totals[0], totals[1], totals[2], rate(totals[1], totals[2]), llm, agreement(llm), totals[7]);
        return new Rules(period.from(), period.to(), summary, items);
    }

    @Transactional(readOnly = true)
    public Trend trend(String ruleId, Period period) {
        String id = ruleId.strip().toUpperCase(Locale.ROOT);
        if (!rules.existsById(id)) throw new EntityNotFoundException();
        return new Trend(id, period.from(), period.to(),
                buckets(repository.ruleByWeek(id, period.start(), period.end())),
                buckets(repository.ruleByVersion(id, period.start(), period.end())));
    }

    @Transactional(readOnly = true)
    public Queue queue(QueueFilter filter, Period period) {
        long offset = (long) (filter.page() - 1) * filter.pageSize();
        var rows = repository.queue(filter.type(), filter.ruleId(), filter.status(), period.start(), period.end(),
                filter.pageSize(), offset);
        long total = repository.queueCount(filter.type(), filter.ruleId(), filter.status(), period.start(), period.end());
        return new Queue(rows.stream().map(QualityService::item).toList(), total, filter.page(), filter.pageSize());
    }

    /** Сохраняет решение по отметке; повторный вызов меняет решение. */
    @Transactional
    public Review review(UUID feedbackId, UUID reviewerId, ReviewStatus status, String issueUrl) {
        if (status == null) throw new IllegalArgumentException("status");
        if (repository.liveFeedback(feedbackId) == 0) throw new EntityNotFoundException();
        FeedbackReview review = repository.findById(feedbackId).orElseGet(() -> new FeedbackReview(feedbackId));
        review.setStatus(status);
        review.setIssueUrl(issueUrl == null || issueUrl.isBlank() ? null : issueUrl.strip());
        var reviewer = users.findById(reviewerId).orElseThrow(EntityNotFoundException::new);
        review.setReviewer(reviewer);
        review.setReviewedAt(Instant.now());
        repository.save(review);
        return new Review(review.getStatus(), review.getIssueUrl(), reviewer.getLogin(), review.getReviewedAt());
    }

    /** Возвращает отметку в статус «новая». */
    @Transactional
    public void reopen(UUID feedbackId) {
        if (repository.liveFeedback(feedbackId) == 0) throw new EntityNotFoundException();
        repository.findById(feedbackId).ifPresent(repository::delete);
    }

    /**
     * Проверка порога уверенности LLM по отметкам (#123): пороги 0.50–0.90 с шагом 0.05, текущий —
     * {@link ru.ssau.autoreview.llm.LlmVerifier#DEFAULT_THRESHOLD}. Учитываются только замечания, по которым модель
     * ответила ({@code verified=true}); отметки без ответа считаются отдельно в {@code no_answer}.
     */
    @Transactional(readOnly = true)
    public ru.ssau.autoreview.dto.feedback.QualityReport.Threshold threshold(Period period) {
        var all = repository.verifiedMarks(period.start(), period.end());
        // Только отметки на замечаниях, по которым модель ответила: при verified=false уверенность служебная.
        var marks = all.stream().filter(row -> Boolean.TRUE.equals(row[2])).toList();
        long noAnswer = all.size() - marks.size();
        long falsePositive = marks.stream().filter(row -> FeedbackType.false_positive.name().equals(row[1])).count();
        long fixed = marks.size() - falsePositive;
        var current = BigDecimal.valueOf(ru.ssau.autoreview.llm.LlmVerifier.DEFAULT_THRESHOLD).setScale(2, java.math.RoundingMode.HALF_UP);
        var items = new ArrayList<ru.ssau.autoreview.dto.feedback.QualityReport.ThresholdRow>();
        for (int step = 50; step <= 90; step += 5) {
            var threshold = BigDecimal.valueOf(step, 2);
            long hidden = 0;
            long lost = 0;
            for (Object[] row : marks) {
                if (new BigDecimal(String.valueOf(row[0])).compareTo(threshold) >= 0) continue;
                if (FeedbackType.false_positive.name().equals(row[1])) hidden++; else lost++;
            }
            items.add(new ru.ssau.autoreview.dto.feedback.QualityReport.ThresholdRow(threshold, threshold.compareTo(current) == 0,
                    hidden, lost, falsePositive == 0 ? null : round((double) hidden / falsePositive),
                    fixed == 0 ? null : round((double) lost / fixed)));
        }
        return new ru.ssau.autoreview.dto.feedback.QualityReport.Threshold(period.from(), period.to(), falsePositive, fixed,
                noAnswer, items);
    }

    // CSV --------------------------------------------------------------------------------------------------------

    public String rulesCsv(Rules report) {
        var csv = new StringBuilder(BOM).append(row("rule_id", "title", "category", "findings", "false_positive", "fixed",
                "false_positive_rate", "llm_agreement", "confirmed_and_fixed", "rejected_and_false_positive",
                "confirmed_but_false_positive", "rejected_but_fixed", "llm_no_answer", "unreviewed"));
        for (RuleRow r : report.items()) {
            csv.append(row(r.rule_id(), r.title(), r.category().name(), r.findings(), r.false_positive(), r.fixed(),
                    r.false_positive_rate(), r.llm_agreement(), r.llm().confirmed_and_fixed(),
                    r.llm().rejected_and_false_positive(), r.llm().confirmed_but_false_positive(),
                    r.llm().rejected_but_fixed(), r.llm().no_answer(), r.unreviewed()));
        }
        return csv.toString();
    }

    public String queueCsv(Queue queue) {
        var csv = new StringBuilder(BOM).append(row("feedback_id", "type", "rule_id", "severity", "llm_decision", "llm_confidence",
                "repo", "pr_number", "file", "line", "snippet", "comment", "version", "created_at", "review_status",
                "issue_url", "reviewer", "reviewed_at"));
        for (QueueItem i : queue.items()) {
            var review = i.review();
            csv.append(row(i.id(), i.type(), i.rule_id(), i.severity(), i.llm_decision(), i.llm_confidence(), i.repo(), i.pr_number(),
                    i.file(), i.line_start(), i.snippet(), i.comment(), i.version(), i.created_at(),
                    review == null ? "new" : review.status(), review == null ? null : review.issue_url(),
                    review == null ? null : review.reviewer(), review == null ? null : review.reviewed_at()));
        }
        return csv.toString();
    }

    private static final String BOM = "﻿";

    /**
     * Строка CSV (RFC 4180, разделитель запятая). Ячейка, начинающаяся с {@code = + - @}, табуляции или CR,
     * получает апостроф: комментарии пишут пользователи, а таблица не должна выполнить их как формулу.
     */
    static String row(Object... cells) {
        var line = new StringBuilder();
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) line.append(',');
            String value = cells[i] == null ? "" : String.valueOf(cells[i]);
            if (!value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0 && !(cells[i] instanceof Number)) {
                value = "'" + value;
            }
            if (value.matches("(?s).*[\",\n\r].*")) value = '"' + value.replace("\"", "\"\"") + '"';
            line.append(value);
        }
        return line.append("\r\n").toString();
    }

    // Преобразование строк нативных запросов ------------------------------------------------------------------

    private static long[] counts(Object[] row, int from) {
        long[] counts = new long[COUNTERS];
        for (int i = 0; i < counts.length; i++) counts[i] = ((Number) row[from + i]).longValue();
        return counts;
    }

    private static Llm llm(long[] c) {
        return new Llm(c[5], c[6], c[3], c[4], c[8]);
    }

    static Double rate(long falsePositive, long fixed) {
        long marks = falsePositive + fixed;
        return marks == 0 ? null : round((double) falsePositive / marks);
    }

    private static Double agreement(Llm llm) {
        long agree = llm.confirmed_and_fixed() + llm.rejected_and_false_positive();
        long all = agree + llm.confirmed_but_false_positive() + llm.rejected_but_fixed();
        return all == 0 ? null : round((double) agree / all);
    }

    private static Double round(double value) {
        return Math.round(value * 1000) / 1000.0;
    }

    private static List<Bucket> buckets(List<Object[]> rows) {
        return rows.stream().map(row -> {
            long[] c = counts(row, 1);
            return new Bucket(String.valueOf(row[0]), c[0], c[1], c[2], rate(c[1], c[2]));
        }).toList();
    }

    private static QueueItem item(Object[] r) {
        var review = r[17] == null ? null : new Review(ReviewStatus.valueOf((String) r[17]), (String) r[18], (String) r[19],
                instant(r[20]));
        return new QueueItem(uuid(r[0]), (String) r[1], (String) r[2], instant(r[3]), instant(r[4]), uuid(r[5]),
                (String) r[6], (String) r[7], (Boolean) r[8], (BigDecimal) r[9], (String) r[12],
                ((Number) r[10]).intValue(), (String) r[11], uuid(r[13]), (String) r[14],
                r[15] == null ? null : ((Number) r[15]).intValue(), (String) r[16], review, (String) r[21],
                Boolean.TRUE.equals(r[8]) ? (BigDecimal) r[9] : null);
    }

    private static UUID uuid(Object value) {
        return value instanceof UUID id ? id : UUID.fromString(String.valueOf(value));
    }

    static Instant instant(Object value) {
        if (value == null) return null;
        if (value instanceof Instant instant) return instant;
        if (value instanceof OffsetDateTime time) return time.toInstant();
        if (value instanceof ZonedDateTime time) return time.toInstant();
        if (value instanceof Timestamp time) return time.toInstant();
        throw new IllegalStateException("Unexpected timestamp type " + value.getClass().getName());
    }
}
