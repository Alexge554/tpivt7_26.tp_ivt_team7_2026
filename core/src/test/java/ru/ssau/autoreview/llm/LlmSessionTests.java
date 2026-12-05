package ru.ssau.autoreview.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import ru.ssau.autoreview.entity.enums.LlmPurpose;
import ru.ssau.autoreview.llm.prompt.PromptBuilder;
import ru.ssau.autoreview.llm.prompt.PromptCatalog;
import static org.junit.jupiter.api.Assertions.*;

class LlmSessionTests {
    static final ObjectMapper MAPPER = new ObjectMapper();

    /** Кэш в памяти вместо БД. */
    static final class MemoryCache extends LlmCacheService {
        final Map<String, JsonNode> entries = new HashMap<>();
        MemoryCache() { super(null, null, MAPPER); }
        @Override public Optional<JsonNode> find(Key key) { return Optional.ofNullable(entries.get(key.value())); }
        @Override public void store(Key key, JsonNode answer) { entries.put(key.value(), answer); }
    }

    final PromptCatalog catalog = new PromptCatalog(MAPPER);
    final PromptBuilder builder = new PromptBuilder(catalog, MAPPER);
    final MemoryCache cache = new MemoryCache();
    final AtomicInteger calls = new AtomicInteger();

    PromptBuilder.Prepared prompt(String text) {
        return builder.build(catalog.find("SEC-004", "verify").orElseThrow(),
                new PromptBuilder.RuleInfo("SEC-004", "XSS", "HTML без экранирования."),
                new PromptBuilder.Input("A.tsx", "export function A({ c }) {\n  return <div dangerouslySetInnerHTML={{ __html: " + text + " }} />;\n}", 2, 2, null));
    }

    static String answer(String text) {
        return "{\"verdict\":\"problem\",\"confidence\":0.9,\"quote\":\"return <div dangerouslySetInnerHTML={{ __html: "
                + text + " }} />;\",\"reason\":\"Данные выводятся как HTML.\"}";
    }

    StubLlmProvider stub(java.util.function.Function<LlmRequest, String> reply) {
        return new StubLlmProvider("stub-model-1", request -> { calls.incrementAndGet(); return reply.apply(request); });
    }

    LlmSession session(LlmProvider provider, int budget) {
        return new LlmSession(provider, new LlmGateway(provider, 2), cache, catalog, budget);
    }

    @Test void secondIdenticalRequestComesFromCache() {
        var provider = stub(request -> answer("c.text"));
        var first = session(provider, 10);
        assertFalse(first.ask(prompt("c.text"), LlmPurpose.verify).cached());

        var second = session(provider, 10); // повторный анализ того же кода
        var result = second.ask(prompt("c.text"), LlmPurpose.verify);
        assertTrue(result.cached());
        assertEquals("problem", result.json().path("verdict").asText());
        assertEquals(1, calls.get());
        var stats = second.stats();
        assertEquals(0, stats.requests());
        assertEquals(1, stats.cacheHits());
        assertNull(stats.available());
    }

    @Test void budgetLimitsRequests() {
        var session = session(stub(request -> answer(request.user().contains("a.html") ? "a.html" : "b.html")), 1);
        session.ask(prompt("a.html"), LlmPurpose.verify);
        assertFalse(session.budgetLeft());
        var error = assertThrows(LlmException.class, () -> session.ask(prompt("b.html"), LlmPurpose.verify));
        assertEquals(LlmException.BUDGET_EXHAUSTED, error.code());
        assertEquals(1, calls.get());
        assertEquals(1, session.stats().requests());
        assertTrue(session.stats().available());
    }

    @Test void invalidAnswersCountTowardBudget() {
        var session = session(stub(request -> "{\"verdict\":\"maybe\"}"), 10);
        assertEquals(LlmException.INVALID_RESPONSE,
                assertThrows(LlmException.class, () -> session.ask(prompt("c.text"), LlmPurpose.verify)).code());
        assertEquals(3, session.stats().requests());
        assertTrue(cache.entries.isEmpty());
    }

    @Test void unavailableProviderFailsFastButCacheStillServes() {
        var cachedSession = session(stub(request -> answer("c.text")), 10);
        cachedSession.ask(prompt("c.text"), LlmPurpose.verify);

        var unavailable = new StubLlmProvider("stub-model-1", request -> {
            calls.incrementAndGet();
            throw new LlmException(LlmException.UNAVAILABLE, "сеть", false);
        });
        var session = session(unavailable, 10);
        assertEquals(LlmException.UNAVAILABLE,
                assertThrows(LlmException.class, () -> session.ask(prompt("x.html"), LlmPurpose.verify)).code());
        int before = calls.get();
        assertEquals(LlmException.UNAVAILABLE,
                assertThrows(LlmException.class, () -> session.ask(prompt("y.html"), LlmPurpose.verify)).code());
        assertEquals(before, calls.get(), "после недоступности провайдер больше не вызывается");
        assertTrue(session.ask(prompt("c.text"), LlmPurpose.verify).cached());
        var stats = session.stats();
        assertFalse(stats.available());
        assertEquals(LlmException.UNAVAILABLE, stats.versions().get("error"));
    }

    @Test void statsDescribeModelAndPrompts() {
        var session = session(stub(request -> answer("c.text")), 200);
        session.ask(prompt("c.text"), LlmPurpose.verify);
        var stats = session.stats();
        assertEquals("local", stats.providerKind());
        assertEquals("stub", stats.versions().get("provider"));
        assertEquals("stub-model-1", stats.versions().get("model"));
        assertEquals(List.of("stub-model-1"), stats.versions().get("models"));
        assertEquals(List.of("SEC-004/verify.v1+schema.v1"), stats.versions().get("prompts"));
        assertEquals("system.v1", stats.versions().get("system_prompt"));
        assertEquals(200, stats.versions().get("budget"));
    }

    @Test void cacheKeyDependsOnModelAndPromptVersion() {
        var base = new LlmCacheService.Key("h", "SEC-004", LlmPurpose.verify, "v1.s1", "system.v1", "deepseek-flash");
        assertEquals(base.value(), new LlmCacheService.Key("h", "SEC-004", LlmPurpose.verify, "v1.s1", "system.v1", "deepseek-flash").value());
        assertNotEquals(base.value(), new LlmCacheService.Key("h", "SEC-004", LlmPurpose.verify, "v1.s1", "system.v1", "deepseek-v4-pro").value());
        assertNotEquals(base.value(), new LlmCacheService.Key("h", "SEC-004", LlmPurpose.verify, "v2.s1", "system.v1", "deepseek-flash").value());
        assertNotEquals(base.value(), new LlmCacheService.Key("h2", "SEC-004", LlmPurpose.verify, "v1.s1", "system.v1", "deepseek-flash").value());
        assertTrue(base.value().matches("[0-9a-f]{64}"));
    }
}
