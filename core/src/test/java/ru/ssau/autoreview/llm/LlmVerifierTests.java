package ru.ssau.autoreview.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.entity.enums.Severity;
import ru.ssau.autoreview.llm.prompt.PromptBuilder;
import ru.ssau.autoreview.llm.prompt.PromptCatalog;
import static org.junit.jupiter.api.Assertions.*;

class LlmVerifierTests {
    static final ObjectMapper MAPPER = new ObjectMapper();
    static final String SOURCE = "export function Comment({ c }) {\n  return <div dangerouslySetInnerHTML={{ __html: c.text }} />;\n}\n";
    static final String QUOTE = "return <div dangerouslySetInnerHTML={{ __html: c.text }} />;";

    final PromptCatalog catalog = new PromptCatalog(MAPPER);

    static SecurityFinding finding(String rule, int line, Severity severity, boolean suppressed) {
        return new SecurityFinding(rule, "Security", severity, 1.0, null, "Comment.tsx", line, line, QUOTE,
                "HTML выводится без экранирования.", "Используйте DOMPurify.", null, suppressed);
    }

    static String answer(String verdict, double confidence) {
        return "{\"verdict\":\"" + verdict + "\",\"confidence\":" + confidence + ",\"quote\":\"" + QUOTE
                + "\",\"reason\":\"Проверено.\"}";
    }

    @Test void confirmedAndRejectedFindings() {
        var run = new Verifier(request -> answer("problem", 0.85), 10).run;
        var result = run.verify("Comment.tsx", SOURCE, List.of(finding("SEC-004", 2, Severity.HIGH, false)));
        assertEquals(Boolean.TRUE, result.getFirst().verified());
        assertEquals(0.85, result.getFirst().confidence());

        var rejectedRun = new Verifier(request -> answer("not_problem", 0.75), 10).run;
        var rejected = rejectedRun.verify("Comment.tsx", SOURCE, List.of(finding("SEC-004", 2, Severity.HIGH, false)));
        assertEquals(0.25, rejected.getFirst().confidence());
        assertEquals(1, rejectedRun.summary().get("rejected"));
        assertEquals(0, rejectedRun.summary().get("confirmed"));
    }

    @Test void skipsRulesWithoutPromptSuppressedAndInfo() {
        var verifier = new Verifier(request -> { throw new AssertionError("LLM не должна вызываться"); }, 10);
        var input = List.of(finding("SEC-001", 2, Severity.HIGH, false), finding("SEC-004", 2, Severity.HIGH, true),
                finding("SEC-004", 2, Severity.INFO, false));
        var result = verifier.run.verify("Comment.tsx", SOURCE, input);
        assertEquals(input, result);
        assertEquals(0, verifier.run.summary().get("checked"));
    }

    @Test void failuresMarkFindingUnverified() {
        var run = new Verifier(request -> "{\"verdict\":\"maybe\"}", 10).run;
        var result = run.verify("Comment.tsx", SOURCE, List.of(finding("SEC-004", 2, Severity.HIGH, false)));
        assertEquals(Boolean.FALSE, result.getFirst().verified());
        assertEquals(LlmVerifier.UNAVAILABLE_CONFIDENCE, result.getFirst().confidence());
        var summary = run.summary();
        assertEquals(1, summary.get("unverified"));
        assertEquals(Map.of(LlmException.INVALID_RESPONSE, 1), summary.get("errors"));
        assertEquals(3, summary.get("requests"));
    }

    @Test void budgetExhaustionDoesNotStopAnalysis() {
        var run = new Verifier(request -> answer("problem", 0.9), 1).run;
        var two = List.of(finding("SEC-004", 2, Severity.HIGH, false), finding("SEC-004", 1, Severity.HIGH, false));
        var result = run.verify("Comment.tsx", SOURCE, two);
        assertEquals(Boolean.TRUE, result.get(0).verified());
        // Вторая строка — другой фрагмент кода? Нет: метод тот же, поэтому ответ берётся из кэша.
        assertEquals(Boolean.TRUE, result.get(1).verified());
        assertEquals(1, run.summary().get("requests"));
        assertEquals(1, run.summary().get("cache_hits"));
    }

    @Test void roundsConfidence() {
        assertEquals(0.33, LlmVerifier.round(1 - 0.666));
        assertEquals(1.0, LlmVerifier.round(1.4));
        assertEquals(0.0, LlmVerifier.round(-0.2));
    }

    static final String CONTROLLER = String.join("\n",
            "@RestController",
            "public class PostController {",
            "    @PostMapping(\"/posts\")",
            "    public Post create(@RequestBody PostDto dto) {",
            "        return posts.save(new Post(dto.title()));",
            "    }",
            "    @DeleteMapping(\"/posts/{id}\")",
            "    public void delete(@PathVariable Long id) {",
            "        posts.deleteById(id);",
            "    }",
            "    @PostMapping(\"/login\")",
            "    public Session login(@RequestBody Credentials c) {",
            "        return auth.login(c);",
            "    }",
            "}");

    static String llmAnswer(LlmRequest request) {
        String user = request.user();
        boolean rel = user.contains("## Правило REL-002");
        boolean create = user.contains("Обработчик create");
        boolean login = user.contains("Обработчик login");
        if (rel) {
            if (login) return "{\"verdict\":\"not_problem\",\"confidence\":0.8,\"unchecked_fields\":[],"
                    + "\"evidence\":\"return auth.login(c);\",\"reason\":\"Проверяется в сервисе.\"}";
            return "{\"verdict\":\"problem\",\"confidence\":0.9,\"unchecked_fields\":[\"title\"],"
                    + "\"evidence\":\"return posts.save(new Post(dto.title()));\",\"reason\":\"Нет @Valid.\"}";
        }
        if (create) return "{\"protected\":\"unknown\",\"ownership_checked\":\"not_applicable\",\"confidence\":0.6,"
                + "\"evidence\":\"@PostMapping(\\\"/posts\\\")\",\"reason\":\"Защита может быть глобальной.\"}";
        return "{\"protected\":\"no\",\"ownership_checked\":\"no\",\"confidence\":0.85,"
                + "\"evidence\":\"posts.deleteById(id);\",\"reason\":\"Удаление без проверки доступа.\"}";
    }

    @Test void llmRulesReportValidationAndAuthorization() {
        var verifier = new Verifier(LlmVerifierTests::llmAnswer, 20);
        var found = verifier.run.checkRules("src/PostController.java", CONTROLLER, ru.ssau.autoreview.entity.enums.Platform.java,
                java.util.Set.of("REL-002", "SEC-003"));
        var summary = found.stream().map(f -> f.ruleId() + "@" + f.lineStart() + "/" + f.severity()).toList();
        assertEquals(List.of("REL-002@4/MEDIUM", "SEC-003@8/HIGH"), summary);
        var rel = found.get(0);
        assertTrue(rel.message().contains("title"));
        assertEquals(Boolean.TRUE, rel.verified());
        assertEquals(0.9, rel.confidence());
        assertEquals("Reliability", rel.category());
        assertEquals(6, rel.lineEnd());
        var sec = found.get(1);
        assertEquals("Security", sec.category());
        assertTrue(sec.message().contains("DELETE /posts/{id}"));
        var rules = (Map<?, ?>) verifier.run.summary().get("rules");
        assertEquals(Map.of("handlers", 2, "findings", 1), rules.get("REL-002"));
        assertEquals(Map.of("handlers", 2, "findings", 1), rules.get("SEC-003"), "/login пропущен как публичный");
    }

    @Test void ownershipProblemIsMedium() {
        var verifier = new Verifier(request -> "{\"protected\":\"yes\",\"ownership_checked\":\"no\",\"confidence\":0.7,"
                + "\"evidence\":\"posts.deleteById(id);\",\"reason\":\"Нет проверки владельца.\"}", 20);
        var found = verifier.run.checkRules("src/PostController.java", CONTROLLER, ru.ssau.autoreview.entity.enums.Platform.java,
                java.util.Set.of("SEC-003"));
        assertEquals(2, found.size());
        assertTrue(found.stream().allMatch(f -> f.severity() == Severity.MEDIUM && f.message().contains("IDOR")));
    }

    @Test void llmRulesSkipOtherPlatformsAndFailures() {
        var verifier = new Verifier(request -> { throw new LlmException(LlmException.UNAVAILABLE, "down", false); }, 20);
        assertTrue(verifier.run.checkRules("A.tsx", SOURCE, ru.ssau.autoreview.entity.enums.Platform.react,
                java.util.Set.of("REL-002", "SEC-003")).isEmpty());
        assertTrue(verifier.run.checkRules("src/PostController.java", CONTROLLER, ru.ssau.autoreview.entity.enums.Platform.java,
                java.util.Set.of("REL-002", "SEC-003")).isEmpty());
        assertEquals(Map.of(LlmException.UNAVAILABLE, 4), verifier.run.summary().get("errors"));
        assertEquals(Boolean.FALSE, verifier.run.stats().available());
    }

    @Test void suppressedLlmRuleFinding() {
        String source = CONTROLLER.replace("    @DeleteMapping", "    // reviewer-ignore: SEC-003 защищено шлюзом\n    @DeleteMapping");
        var verifier = new Verifier(LlmVerifierTests::llmAnswer, 20);
        var found = verifier.run.checkRules("src/PostController.java", source, ru.ssau.autoreview.entity.enums.Platform.java,
                java.util.Set.of("SEC-003"));
        assertEquals(1, found.size());
        assertTrue(found.getFirst().suppressed());
    }

    /** Верификатор без БД: описание правила из пустого репозитория не нужно. */
    static String explainAnswer(LlmRequest request) {
        if (!request.user().contains("Опиши её для этого кода")) return answer("problem", 0.9);
        return "{\"message\":\"Поле c.text из пропсов выводится как HTML: скрипт в комментарии выполнится.\","
                + "\"recommendation\":\"Очистите c.text через DOMPurify.sanitize перед выводом.\",\"quote\":\"" + QUOTE + "\"}";
    }

    @Test void explanationReplacesTemplateTexts() {
        var run = new Verifier(LlmVerifierTests::explainAnswer, 10).run;
        var shown = finding("SEC-004", 2, Severity.HIGH, false);
        var low = new SecurityFinding("SEC-004", "Security", Severity.HIGH, 0.3, true, "Comment.tsx", 2, 2, QUOTE,
                "Шаблон", "Шаблон", null, false);
        var result = run.explain("Comment.tsx", SOURCE, List.of(shown, low, finding("SEC-004", 2, Severity.INFO, false)));
        assertTrue(result.get(0).message().contains("c.text"), result.get(0).message());
        assertTrue(result.get(0).recommendation().contains("DOMPurify.sanitize"));
        assertEquals(shown.confidence(), result.get(0).confidence());
        assertEquals("Шаблон", result.get(1).message(), "ниже порога не объясняется");
        assertEquals("HTML выводится без экранирования.", result.get(2).message(), "INFO не объясняется");
        assertEquals(1, run.summary().get("explained"));

        // Другая строка того же метода — отдельный запрос, а не ответ из кэша
        var second = run.explain("Comment.tsx", SOURCE, List.of(finding("SEC-004", 1, Severity.HIGH, false)));
        assertTrue(second.getFirst().message().contains("c.text"));
        assertEquals(0, run.summary().get("cache_hits"));
    }

    @Test void failedExplanationKeepsTemplateAndRespectsLimit() {
        var run = new Verifier(request -> "{\"message\":\"нет цитаты\"}", 10).run;
        var input = finding("SEC-004", 2, Severity.HIGH, false);
        var result = run.explain("Comment.tsx", SOURCE, List.of(input));
        assertEquals(input, result.getFirst());
        assertEquals(Map.of(LlmException.INVALID_RESPONSE, 1), run.summary().get("errors"));

        var limited = new Verifier(LlmVerifierTests::explainAnswer, 10, 0).run;
        assertEquals(List.of(input), limited.explain("Comment.tsx", SOURCE, List.of(input)));
        assertEquals(0, limited.summary().get("requests"));
    }

    final class Verifier {
        final LlmVerifier.Run run;
        Verifier(Function<LlmRequest, String> answer, int budget) {
            this(answer, budget, 50);
        }

        Verifier(Function<LlmRequest, String> answer, int budget, int maxExplanations) {
            var provider = new StubLlmProvider("stub-model", answer);
            var service = new LlmService(provider, new LlmGateway(provider, 2), new LlmSessionTests.MemoryCache(), catalog, budget);
            var rules = (ru.ssau.autoreview.repository.RuleRepository) java.lang.reflect.Proxy.newProxyInstance(
                    getClass().getClassLoader(), new Class<?>[] {ru.ssau.autoreview.repository.RuleRepository.class},
                    (proxy, method, args) -> method.getName().equals("findById") ? java.util.Optional.empty() : null);
            run = new LlmVerifier(service, catalog, new PromptBuilder(catalog, MAPPER), rules, maxExplanations).start();
        }
    }
}
