package ru.ssau.autoreview.dto.analysis;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import ru.ssau.autoreview.entity.enums.Severity;
import ru.ssau.autoreview.entity.enums.SuppressionReason;

/** Transport format from section 4 of the rule specification; independent of persistence. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record SecurityFinding(
        @JsonProperty("rule_id") String ruleId,
        String category,
        Severity severity,
        double confidence,
        Boolean verified,
        String file,
        @JsonProperty("line_start") int lineStart,
        @JsonProperty("line_end") int lineEnd,
        String snippet,
        String message,
        String recommendation,
        @JsonProperty("suggested_fix") String suggestedFix,
        boolean suppressed,
        @JsonInclude(JsonInclude.Include.NON_NULL) Integer complexity,
        @JsonInclude(JsonInclude.Include.NON_NULL) @JsonProperty("column_start") Integer columnStart,
        @JsonInclude(JsonInclude.Include.NON_NULL) @JsonProperty("suppression_reason") SuppressionReason suppressionReason,
        @JsonInclude(JsonInclude.Include.NON_NULL) @JsonProperty("found_again") Boolean foundAgain) {

    public SecurityFinding(String ruleId, String category, Severity severity, double confidence, Boolean verified,
            String file, int lineStart, int lineEnd, String snippet, String message, String recommendation,
            String suggestedFix, boolean suppressed, Integer complexity, Integer columnStart) {
        this(ruleId, category, severity, confidence, verified, file, lineStart, lineEnd, snippet, message, recommendation,
                suggestedFix, suppressed, complexity, columnStart, null, null);
    }

    public SecurityFinding(String ruleId, String category, Severity severity, double confidence, Boolean verified,
            String file, int lineStart, int lineEnd, String snippet, String message, String recommendation,
            String suggestedFix, boolean suppressed) {
        this(ruleId, category, severity, confidence, verified, file, lineStart, lineEnd, snippet, message, recommendation,
                suggestedFix, suppressed, null, null);
    }

    /** Копия, подавленная отметкой «Ложное срабатывание» в проекте (FR-61). */
    public SecurityFinding suppressedByFeedback() {
        return new SecurityFinding(ruleId, category, severity, confidence, verified, file, lineStart, lineEnd, snippet,
                message, recommendation, suggestedFix, true, complexity, columnStart, SuppressionReason.feedback, foundAgain);
    }

    /** Копия с пометкой «Найдено снова»: в прошлом анализе PR замечание отмечено как исправленное. */
    public SecurityFinding markedFoundAgain() {
        return new SecurityFinding(ruleId, category, severity, confidence, verified, file, lineStart, lineEnd, snippet,
                message, recommendation, suggestedFix, suppressed, complexity, columnStart, suppressionReason, true);
    }

    /** Причина подавления: отметка пользователя или, по умолчанию, комментарий в коде; null, если не подавлено. */
    public SuppressionReason reason() {
        if (!suppressed) return null;
        return suppressionReason == null ? SuppressionReason.comment : suppressionReason;
    }
}
