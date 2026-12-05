package ru.ssau.autoreview.llm;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.entity.enums.LlmPurpose;
import ru.ssau.autoreview.entity.enums.Severity;
import ru.ssau.autoreview.llm.prompt.PromptBuilder;
import ru.ssau.autoreview.llm.prompt.PromptCatalog;
import ru.ssau.autoreview.llm.prompt.PromptTemplate;
import ru.ssau.autoreview.repository.RuleRepository;

/**
 * Подтверждение замечаний статических правил с помощью LLM (FR-20). Проверяются правила, для которых есть
 * промпт {@code prompts/<RULE>/verify}. Модель отвечает «проблема / не проблема» с уверенностью:
 * <ul>
 *   <li>problem с уверенностью c → {@code verified=true}, {@code confidence=c};</li>
 *   <li>not_problem с уверенностью c → {@code verified=true}, {@code confidence=1−c}: замечание ниже порога 0.6
 *       скрывается в отчёте (раздел 4.1 спецификации), но остаётся в JSON;</li>
 *   <li>LLM недоступна, бюджет исчерпан или ответ не прошёл проверку → {@code verified=false},
 *       {@code confidence=0.7} (раздел 4 спецификации).</li>
 * </ul>
 * Подавленные замечания и замечания INFO модели не отправляются.
 */
@Component
public class LlmVerifier {
    /** Уверенность замечания, если подтверждение требовалось, но LLM была недоступна (раздел 4 спецификации). */
    public static final double UNAVAILABLE_CONFIDENCE = 0.7;
    /** Порог показа замечаний в отчёте по умолчанию (раздел 4.1 спецификации). */
    public static final double DEFAULT_THRESHOLD = 0.6;
    private static final Logger log = LoggerFactory.getLogger(LlmVerifier.class);

    private final LlmService llm;
    private final PromptCatalog catalog;
    private final PromptBuilder builder;
    private final RuleRepository rules;

    public LlmVerifier(LlmService llm, PromptCatalog catalog, PromptBuilder builder, RuleRepository rules) {
        this.llm = llm;
        this.catalog = catalog;
        this.builder = builder;
        this.rules = rules;
    }

    /** Подтверждение в рамках одного анализа. */
    public Run start() {
        return new Run(llm.open());
    }

    public final class Run {
        private final LlmSession session;
        private final Map<String, Optional<PromptTemplate>> templates = new HashMap<>();
        private final Map<String, PromptBuilder.RuleInfo> ruleInfo = new HashMap<>();
        private int checked;
        private int confirmed;
        private int rejected;
        private int unverified;
        private final Map<String, Integer> errors = new LinkedHashMap<>();

        Run(LlmSession session) {
            this.session = session;
        }

        public boolean verifies(String ruleId) {
            return templates.computeIfAbsent(ruleId, id -> catalog.find(id, "verify")).isPresent();
        }

        /** Замечания файла с заполненными verified и confidence для проверяемых правил. */
        public List<SecurityFinding> verify(String path, String source, List<SecurityFinding> found) {
            var result = new ArrayList<SecurityFinding>(found.size());
            for (SecurityFinding finding : found) {
                if (finding.suppressed() || finding.severity() == Severity.INFO || !verifies(finding.ruleId())) {
                    result.add(finding);
                    continue;
                }
                result.add(verifyOne(path, source, finding));
            }
            return result;
        }

        private SecurityFinding verifyOne(String path, String source, SecurityFinding finding) {
            var template = templates.get(finding.ruleId()).orElseThrow();
            var rule = ruleInfo.computeIfAbsent(finding.ruleId(), this::loadRule);
            try {
                var prompt = builder.build(template, rule, new PromptBuilder.Input(path, source,
                        finding.lineStart(), Math.max(finding.lineStart(), finding.lineEnd()), finding.message()));
                var answer = session.ask(prompt, LlmPurpose.verify).json();
                double confidence = answer.path("confidence").asDouble();
                boolean problem = "problem".equals(answer.path("verdict").asText());
                double value = round(problem ? confidence : 1 - confidence);
                checked++;
                if (value >= DEFAULT_THRESHOLD) confirmed++;
                else rejected++;
                return with(finding, value, true);
            } catch (LlmException exception) {
                unverified++;
                errors.merge(exception.code(), 1, Integer::sum);
                return with(finding, UNAVAILABLE_CONFIDENCE, false);
            } catch (RuntimeException exception) {
                // Ошибка сборки промпта или сбой слоя LLM не прерывает анализ (NFR-01).
                log.warn("LLM verification of {} failed: {}", finding.ruleId(), exception.getClass().getSimpleName());
                unverified++;
                errors.merge("llm_internal_error", 1, Integer::sum);
                return with(finding, UNAVAILABLE_CONFIDENCE, false);
            }
        }

        private PromptBuilder.RuleInfo loadRule(String id) {
            return rules.findById(id).map(rule -> new PromptBuilder.RuleInfo(id, rule.getTitle(),
                    rule.getDocs() != null && rule.getDocs().get("what") instanceof String what ? what : ""))
                    .orElse(new PromptBuilder.RuleInfo(id, id, ""));
        }

        public LlmSession.Stats stats() {
            return session.stats();
        }

        /** Раздел summary.llm сводки анализа. */
        public Map<String, Object> summary() {
            var stats = session.stats();
            var summary = new LinkedHashMap<String, Object>();
            summary.put("enabled", true);
            summary.put("available", stats.available());
            summary.put("checked", checked);
            summary.put("confirmed", confirmed);
            summary.put("rejected", rejected);
            summary.put("unverified", unverified);
            summary.put("requests", stats.requests());
            summary.put("cache_hits", stats.cacheHits());
            if (!errors.isEmpty()) summary.put("errors", Map.copyOf(errors));
            return summary;
        }
    }

    static SecurityFinding with(SecurityFinding f, double confidence, boolean verified) {
        return new SecurityFinding(f.ruleId(), f.category(), f.severity(), confidence, verified, f.file(), f.lineStart(),
                f.lineEnd(), f.snippet(), f.message(), f.recommendation(), f.suggestedFix(), f.suppressed());
    }

    static double round(double value) {
        return BigDecimal.valueOf(Math.max(0, Math.min(1, value))).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
