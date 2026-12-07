package ru.ssau.autoreview.dto.analysis;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import ru.ssau.autoreview.entity.enums.Severity;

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
        @JsonInclude(JsonInclude.Include.NON_NULL) @JsonProperty("column_start") Integer columnStart) {

    public SecurityFinding(String ruleId, String category, Severity severity, double confidence, Boolean verified,
            String file, int lineStart, int lineEnd, String snippet, String message, String recommendation,
            String suggestedFix, boolean suppressed) {
        this(ruleId, category, severity, confidence, verified, file, lineStart, lineEnd, snippet, message, recommendation,
                suggestedFix, suppressed, null, null);
    }
}
