package ru.ssau.autoreview.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.ssau.autoreview.entity.FeedbackReview;

/**
 * Решения по отметкам и агрегаты страницы «Качество правил» (#121). Запросы считают только неистёкшие анализы:
 * отметки хранятся вместе с анализом 90 дней.
 */
public interface FeedbackReviewRepository extends JpaRepository<FeedbackReview, UUID> {

    String MARKED = """
            from findings f
            join analyses a on a.id = f.analysis_id
            left join feedback fb on fb.finding_id = f.id
            left join feedback_reviews rv on rv.feedback_id = fb.id
            where a.expires_at > now() and f.created_at >= :from and f.created_at < :to
            """;

    /**
     * Решение модели по замечанию (см. {@code LlmVerifier}): ответила — {@code verified = true}, при этом
     * подтвердила, если уверенность не ниже порога 0.6, и отклонила, если ниже; не ответила (недоступна, бюджет,
     * ответ не прошёл проверку) — {@code verified = false}; не проверялась — {@code verified is null}.
     */
    String COUNTS = """
            count(*) filter (where not f.suppressed) as findings,
            count(fb.id) filter (where fb.type = 'false_positive') as false_positive,
            count(fb.id) filter (where fb.type = 'fixed') as fixed,
            count(fb.id) filter (where fb.type = 'false_positive' and f.verified = true and f.confidence >= 0.6)
                as confirmed_but_false_positive,
            count(fb.id) filter (where fb.type = 'fixed' and f.verified = true and f.confidence < 0.6) as rejected_but_fixed,
            count(fb.id) filter (where fb.type = 'fixed' and f.verified = true and f.confidence >= 0.6) as confirmed_and_fixed,
            count(fb.id) filter (where fb.type = 'false_positive' and f.verified = true and f.confidence < 0.6)
                as rejected_and_false_positive,
            count(fb.id) filter (where fb.type = 'false_positive' and rv.feedback_id is null) as unreviewed,
            count(fb.id) filter (where f.verified = false) as no_answer
            """;

    /** По правилу: id, title, category, затем счётчики в порядке {@link #COUNTS}. */
    @Query(nativeQuery = true, value = "select r.id, r.title, r.category,"
            + " coalesce(s.findings, 0), coalesce(s.false_positive, 0), coalesce(s.fixed, 0),"
            + " coalesce(s.confirmed_but_false_positive, 0), coalesce(s.rejected_but_fixed, 0),"
            + " coalesce(s.confirmed_and_fixed, 0), coalesce(s.rejected_and_false_positive, 0), coalesce(s.unreviewed, 0),"
            + " coalesce(s.no_answer, 0)"
            + " from rules r left join (select f.rule_id, " + COUNTS + MARKED + " group by f.rule_id) s on s.rule_id = r.id"
            + " order by r.id")
    List<Object[]> ruleStats(@Param("from") Instant from, @Param("to") Instant to);

    /** Неделя (понедельник, UTC), затем счётчики {@link #COUNTS} по правилу. */
    @Query(nativeQuery = true, value = "select to_char(date_trunc('week', f.created_at at time zone 'UTC'), 'YYYY-MM-DD') as week, "
            + COUNTS + MARKED + " and f.rule_id = :ruleId group by 1 order by 1")
    List<Object[]> ruleByWeek(@Param("ruleId") String ruleId, @Param("from") Instant from, @Param("to") Instant to);

    /** Версия статического анализатора анализа ({@code versions.static}), затем счётчики {@link #COUNTS}. */
    @Query(nativeQuery = true, value = "select coalesce(a.versions ->> 'static', 'unknown') as version, "
            + COUNTS + MARKED + " and f.rule_id = :ruleId group by 1 order by 1")
    List<Object[]> ruleByVersion(@Param("ruleId") String ruleId, @Param("from") Instant from, @Param("to") Instant to);

    String QUEUE = """
            from feedback fb
            join findings f on f.id = fb.finding_id
            join analyses a on a.id = f.analysis_id
            join analysis_files af on af.id = f.file_id
            left join feedback_reviews rv on rv.feedback_id = fb.id
            left join users ru on ru.id = rv.reviewer_id
            where a.expires_at > now() and fb.created_at >= :from and fb.created_at < :to
              and (:type = 'all' or fb.type = :type)
              and (:ruleId = '' or f.rule_id = :ruleId)
              and (:status = 'all' or (:status = 'new' and rv.feedback_id is null) or rv.status = :status)
            """;

    /**
     * Очередь разбора. Колонки: fb.id, fb.type, fb.comment, fb.created_at, fb.updated_at, f.id, f.rule_id,
     * f.severity, f.verified, f.confidence, f.line_start, f.snippet, af.path, a.id, a.repo_full_name, a.pr_number,
     * версия, rv.status, rv.issue_url, ru.login, rv.reviewed_at, решение модели ({@code confirmed}, {@code rejected},
     * {@code no_answer}, {@code not_checked}).
     */
    @Query(nativeQuery = true, value = "select fb.id, fb.type, fb.comment, fb.created_at, fb.updated_at, f.id as finding_id,"
            + " f.rule_id, f.severity, f.verified, f.confidence, f.line_start, f.snippet, af.path, a.id as analysis_id,"
            + " a.repo_full_name, a.pr_number, coalesce(a.versions ->> 'static', 'unknown'), rv.status, rv.issue_url,"
            + " ru.login, rv.reviewed_at, case when f.verified is null then 'not_checked'"
            + " when f.verified = false then 'no_answer' when f.confidence >= 0.6 then 'confirmed' else 'rejected' end"
            + " " + QUEUE + " order by fb.created_at desc, fb.id limit :limit offset :offset")
    List<Object[]> queue(@Param("type") String type, @Param("ruleId") String ruleId, @Param("status") String status,
            @Param("from") Instant from, @Param("to") Instant to, @Param("limit") int limit, @Param("offset") long offset);

    @Query(nativeQuery = true, value = "select count(*) " + QUEUE)
    long queueCount(@Param("type") String type, @Param("ruleId") String ruleId, @Param("status") String status,
            @Param("from") Instant from, @Param("to") Instant to);

    /**
     * Уверенность, тип отметки и признак ответа модели ({@code verified}) для отметок на замечаниях, отправленных
     * LLM ({@code verified} не null), за период. Отметки без ответа модели в расчёт порога не входят: их
     * уверенность 0.7 служебная, это не оценка модели.
     */
    @Query(nativeQuery = true, value = "select f.confidence, fb.type, f.verified from feedback fb join findings f on f.id = fb.finding_id"
            + " join analyses a on a.id = f.analysis_id where a.expires_at > now() and f.verified is not null"
            + " and fb.created_at >= :from and fb.created_at < :to")
    List<Object[]> verifiedMarks(@Param("from") Instant from, @Param("to") Instant to);

    /** Отметка существует и её анализ не истёк. */
    @Query(nativeQuery = true, value = "select count(*) from feedback fb join findings f on f.id = fb.finding_id"
            + " join analyses a on a.id = f.analysis_id where fb.id = :id and a.expires_at > now()")
    long liveFeedback(@Param("id") UUID id);
}
