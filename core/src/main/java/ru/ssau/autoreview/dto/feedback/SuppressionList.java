package ru.ssau.autoreview.dto.feedback;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import ru.ssau.autoreview.entity.enums.RuleCategory;

/** Ответ {@code GET /projects/{id}/suppressions}. */
public record SuppressionList(List<Item> items, int total) {
    /**
     * Подавление проекта. {@code source} — исходное замечание, если старый анализ ещё не удалён;
     * {@code created_by} — null, если автор удалён.
     */
    public record Item(UUID id, String rule_id, String rule_title, RuleCategory category, String file, String snippet,
            String comment, Author created_by, Instant created_at, Source source) {}

    public record Author(String login, String avatar_url) {}

    public record Source(UUID analysis_id, UUID finding_id, Integer pr_number) {}
}
