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

    /** Верификатор без БД: описание правила из пустого репозитория не нужно. */
    final class Verifier {
        final LlmVerifier.Run run;
        Verifier(Function<LlmRequest, String> answer, int budget) {
            var provider = new StubLlmProvider("stub-model", answer);
            var service = new LlmService(provider, new LlmGateway(provider, 2), new LlmSessionTests.MemoryCache(), catalog, budget);
            var rules = (ru.ssau.autoreview.repository.RuleRepository) java.lang.reflect.Proxy.newProxyInstance(
                    getClass().getClassLoader(), new Class<?>[] {ru.ssau.autoreview.repository.RuleRepository.class},
                    (proxy, method, args) -> method.getName().equals("findById") ? java.util.Optional.empty() : null);
            run = new LlmVerifier(service, catalog, new PromptBuilder(catalog, MAPPER), rules).start();
        }
    }
}
