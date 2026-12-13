package ru.ssau.autoreview.llm;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import ru.ssau.autoreview.analysis.MaintainabilityAnalyzer;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.entity.enums.LlmPurpose;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.entity.enums.Severity;
import ru.ssau.autoreview.llm.prompt.PromptBuilder;
import ru.ssau.autoreview.llm.prompt.PromptCatalog;
import ru.ssau.autoreview.llm.prompt.PromptTemplate;
import ru.ssau.autoreview.llm.rules.HttpHandlers;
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
 *
 * <p>Для показываемых замечаний модель пишет message и recommendation под конкретный код (FR-22). Если ответа
 * нет, остаются тексты из шаблона правила. Число объяснений на анализ ограничено
 * {@code autoreview.llm.max-explanations}, чтобы объяснения не расходовали бюджет, нужный подтверждению.
 *
 * <p>Здесь же выполняются LLM-правила (FR-21), в которых вывод делает модель: REL-002 (валидация входных данных)
 * и SEC-003 (авторизация изменяющей операции). Анализатор находит обработчики HTTP ({@link HttpHandlers}) и
 * собирает контекст, модель отвечает по схеме правила.
 */
@Component
public class LlmVerifier {
    /** Уверенность замечания, если подтверждение требовалось, но LLM была недоступна (раздел 4 спецификации). */
    public static final double UNAVAILABLE_CONFIDENCE = 0.7;
    /** Порог показа замечаний в отчёте по умолчанию (раздел 4.1 спецификации). */
    public static final double DEFAULT_THRESHOLD = 0.6;
    /** Правила, в которых вывод делает модель. */
    public static final Set<String> LLM_RULES = Set.of("REL-002", "SEC-003");
    /** Публичные по назначению маршруты SEC-003 не проверяет (спецификация, «Когда не срабатывает»). */
    private static final Pattern PUBLIC_PATH = Pattern.compile(
            "(?i).*(login|logout|register|signup|sign-up|oauth|health|webhook|csrf|password-reset|forgot).*");
    private static final Logger log = LoggerFactory.getLogger(LlmVerifier.class);

    private final LlmService llm;
    private final PromptCatalog catalog;
    private final PromptBuilder builder;
    private final RuleRepository rules;
    private final int maxExplanations;

    public LlmVerifier(LlmService llm, PromptCatalog catalog, PromptBuilder builder, RuleRepository rules) {
        this(llm, catalog, builder, rules, 50);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public LlmVerifier(LlmService llm, PromptCatalog catalog, PromptBuilder builder, RuleRepository rules,
            @org.springframework.beans.factory.annotation.Value("${autoreview.llm.max-explanations:50}") int maxExplanations) {
        this.llm = llm;
        this.catalog = catalog;
        this.builder = builder;
        this.rules = rules;
        this.maxExplanations = Math.max(0, maxExplanations);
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
        private int explained;
        private int explainAttempts;
        private final Map<String, Integer> errors = new LinkedHashMap<>();
        private final Map<String, int[]> ruleStats = new LinkedHashMap<>(); // правило → {обработчиков, замечаний}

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
                if (MaintainabilityAnalyzer.RULE_ID.equals(finding.ruleId()) || finding.suppressed()
                        || finding.severity() == Severity.INFO || !verifies(finding.ruleId())) {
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

        /**
         * Тексты message и recommendation под конкретный код (FR-22) для замечаний, которые увидит пользователь:
         * не подавленных, не INFO и с уверенностью не ниже порога. Ошибка LLM оставляет текст шаблона.
         */
        public List<SecurityFinding> explain(String path, String source, List<SecurityFinding> found) {
            var result = new ArrayList<SecurityFinding>(found.size());
            for (SecurityFinding finding : found) {
                if (MaintainabilityAnalyzer.RULE_ID.equals(finding.ruleId()) || finding.suppressed() || finding.severity() == Severity.INFO
                        || finding.confidence() < DEFAULT_THRESHOLD || explainAttempts >= maxExplanations) {
                    result.add(finding);
                    continue;
                }
                result.add(explainOne(path, source, finding));
            }
            return result;
        }

        private SecurityFinding explainOne(String path, String source, SecurityFinding finding) {
            var template = catalog.find(finding.ruleId(), "explain");
            if (template.isEmpty()) return finding;
            explainAttempts++;
            try {
                var prompt = builder.build(template.get(), ruleInfo.computeIfAbsent(finding.ruleId(), this::loadRule),
                        new PromptBuilder.Input(path, source, finding.lineStart(),
                                Math.max(finding.lineStart(), finding.lineEnd()), finding.message()));
                var answer = session.ask(prompt, LlmPurpose.explain).json();
                explained++;
                return new SecurityFinding(finding.ruleId(), finding.category(), finding.severity(), finding.confidence(),
                        finding.verified(), finding.file(), finding.lineStart(), finding.lineEnd(), finding.snippet(),
                        answer.path("message").asText().strip(), answer.path("recommendation").asText().strip(),
                        finding.suggestedFix(), finding.suppressed(), finding.complexity(), finding.columnStart(),
                        finding.suppressionReason(), finding.foundAgain());
            } catch (LlmException exception) {
                errors.merge(exception.code(), 1, Integer::sum);
                return finding;
            } catch (RuntimeException exception) {
                log.warn("LLM explanation of {} failed: {}", finding.ruleId(), exception.getClass().getSimpleName());
                errors.merge("llm_internal_error", 1, Integer::sum);
                return finding;
            }
        }

        /**
         * LLM-правила для файла: обработчики HTTP и вывод модели. Ошибка LLM по обработчику не прерывает анализ:
         * обработчик пропускается, код ошибки попадает в сводку.
         */
        public List<SecurityFinding> checkRules(String path, String source, Platform platform, Set<String> enabled) {
            var result = new ArrayList<SecurityFinding>();
            if (platform != Platform.java && platform != Platform.ts_backend) return result;
            boolean rel = enabled.contains("REL-002");
            boolean sec = enabled.contains("SEC-003");
            if (!rel && !sec) return result;
            String[] lines = source.split("\n", -1);
            for (var handler : HttpHandlers.find(source, platform)) {
                if (rel && handler.externalInput()) ask("REL-002", path, source, lines, handler).ifPresent(result::add);
                if (sec && handler.mutating() && !PUBLIC_PATH.matcher(handler.path()).matches()) {
                    ask("SEC-003", path, source, lines, handler).ifPresent(result::add);
                }
            }
            return result;
        }

        private Optional<SecurityFinding> ask(String ruleId, String path, String source, String[] lines, HttpHandlers.Handler handler) {
            var template = catalog.find(ruleId, "llm_rule");
            if (template.isEmpty()) return Optional.empty();
            var stats = ruleStats.computeIfAbsent(ruleId, id -> new int[2]);
            stats[0]++;
            try {
                var prompt = builder.build(template.get(), ruleInfo.computeIfAbsent(ruleId, this::loadRule),
                        new PromptBuilder.Input(path, source, handler.bodyLine(), handler.endLine(),
                                "Обработчик " + handler.name() + (handler.path().isEmpty() ? "" : " (" + handler.method() + " " + handler.path() + ")"),
                                handler.context()));
                var answer = session.ask(prompt, LlmPurpose.llm_rule).json();
                var finding = ruleId.equals("REL-002") ? validation(answer, path, lines, handler) : authorization(answer, path, lines, handler);
                if (finding != null) stats[1]++;
                return Optional.ofNullable(finding);
            } catch (LlmException exception) {
                errors.merge(exception.code(), 1, Integer::sum);
                return Optional.empty();
            } catch (RuntimeException exception) {
                log.warn("LLM rule {} failed: {}", ruleId, exception.getClass().getSimpleName());
                errors.merge("llm_internal_error", 1, Integer::sum);
                return Optional.empty();
            }
        }

        private SecurityFinding validation(com.fasterxml.jackson.databind.JsonNode answer, String path, String[] lines,
                HttpHandlers.Handler handler) {
            if (!"problem".equals(answer.path("verdict").asText())) return null;
            var fields = new ArrayList<String>();
            answer.path("unchecked_fields").forEach(field -> fields.add(field.asText()));
            String message = fields.isEmpty()
                    ? "Данные запроса в обработчике " + handler.name() + " используются без проверки."
                    : "Данные запроса в обработчике " + handler.name() + " используются без проверки: "
                            + String.join(", ", fields.subList(0, Math.min(fields.size(), 10))) + ".";
            return llmFinding("REL-002", "Reliability", Severity.MEDIUM, answer, path, lines, handler, message,
                    "Добавьте ограничения в DTO (@NotNull, @NotBlank, @Size, @Pattern) и @Valid в Spring или схему "
                            + "zod/Joi в Express. Проверяйте обязательность, длину, диапазон и формат каждого поля.");
        }

        private SecurityFinding authorization(com.fasterxml.jackson.databind.JsonNode answer, String path, String[] lines,
                HttpHandlers.Handler handler) {
            String isProtected = answer.path("protected").asText();
            String ownership = answer.path("ownership_checked").asText();
            String route = handler.method() + (handler.path().isEmpty() ? "" : " " + handler.path());
            if ("no".equals(isProtected)) {
                return llmFinding("SEC-003", "Security", Severity.HIGH, answer, path, lines, handler,
                        "Изменяющая операция " + route + " не защищена проверкой аутентификации или роли.",
                        "Требуйте аутентификацию на маршруте. В обработчике проверяйте, что объект принадлежит "
                                + "текущему пользователю или у пользователя есть нужная роль.");
            }
            if ("no".equals(ownership)) {
                return llmFinding("SEC-003", "Security", Severity.MEDIUM, answer, path, lines, handler,
                        "Операция " + route + " не проверяет, что объект принадлежит пользователю: возможен IDOR.",
                        "Загрузите объект по id и сравните его владельца с текущим пользователем или проверьте роль "
                                + "до изменения данных.");
            }
            return null;
        }

        private SecurityFinding llmFinding(String ruleId, String category, Severity severity,
                com.fasterxml.jackson.databind.JsonNode answer, String path, String[] lines, HttpHandlers.Handler handler,
                String message, String recommendation) {
            int line = Math.max(1, Math.min(handler.line(), lines.length));
            String snippet = lines[line - 1].stripTrailing();
            if (snippet.length() > 200) snippet = snippet.substring(0, 199) + "…";
            boolean suppressed = false;
            for (int k = Math.max(0, line - 4); k < line; k++) {
                if (Pattern.compile("reviewer-ignore:\\s*" + ruleId + "\\s+\\S").matcher(lines[k]).find()) suppressed = true;
            }
            double confidence = round(answer.path("confidence").asDouble());
            return new SecurityFinding(ruleId, category, severity, confidence, true, path, line,
                    Math.max(line, handler.endLine()), snippet, message, recommendation, null, suppressed);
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
            summary.put("explained", explained);
            summary.put("requests", stats.requests());
            summary.put("cache_hits", stats.cacheHits());
            if (!errors.isEmpty()) summary.put("errors", Map.copyOf(errors));
            if (!ruleStats.isEmpty()) {
                var rules = new LinkedHashMap<String, Object>();
                ruleStats.forEach((id, value) -> rules.put(id, Map.of("handlers", value[0], "findings", value[1])));
                summary.put("rules", rules);
            }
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
