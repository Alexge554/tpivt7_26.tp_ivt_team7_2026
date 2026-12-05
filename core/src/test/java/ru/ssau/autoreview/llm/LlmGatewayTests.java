package ru.ssau.autoreview.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import ru.ssau.autoreview.llm.prompt.PromptBuilder;
import ru.ssau.autoreview.llm.prompt.PromptCatalog;
import static org.junit.jupiter.api.Assertions.*;

class LlmGatewayTests {
    static final ObjectMapper MAPPER = new ObjectMapper();
    final PromptCatalog catalog = new PromptCatalog(MAPPER);
    final PromptBuilder.Prepared prompt = new PromptBuilder(catalog, MAPPER).build(
            catalog.find("SEC-004", "verify").orElseThrow(),
            new PromptBuilder.RuleInfo("SEC-004", "XSS через небезопасный вывод HTML", "HTML выводится без экранирования."),
            new PromptBuilder.Input("Comment.tsx", "export function Comment({ c }) {\n  return <div dangerouslySetInnerHTML={{ __html: c.text }} />;\n}", 2, 2, null));

    static final String VALID = "{\"verdict\":\"problem\",\"confidence\":0.9,"
            + "\"quote\":\"return <div dangerouslySetInnerHTML={{ __html: c.text }} />;\",\"reason\":\"Текст комментария выводится как HTML.\"}";

    @Test void returnsValidatedAnswer() {
        var gateway = new LlmGateway(new StubLlmProvider("stub", r -> VALID), 2);
        var answer = gateway.ask(prompt);
        assertEquals("problem", answer.json().path("verdict").asText());
        assertEquals(1, answer.requests());
    }

    @Test void retriesSchemaViolationsThenSucceeds() {
        var calls = new AtomicInteger();
        var gateway = new LlmGateway(new StubLlmProvider("stub", r -> switch (calls.incrementAndGet()) {
            case 1 -> "{\"verdict\":\"yes\"}";
            case 2 -> "{\"verdict\":\"problem\",\"confidence\":0.9,\"quote\":\"eval(x)\",\"reason\":\"Цитаты нет в коде.\"}";
            default -> VALID;
        }), 2);
        var answer = gateway.ask(prompt);
        assertEquals(3, answer.requests());
    }

    @Test void failsAfterAllRetries() {
        var calls = new AtomicInteger();
        var gateway = new LlmGateway(new StubLlmProvider("stub", r -> { calls.incrementAndGet(); return "{\"verdict\":\"yes\"}"; }), 2);
        var error = assertThrows(LlmException.class, () -> gateway.ask(prompt));
        assertEquals(LlmException.INVALID_RESPONSE, error.code());
        assertEquals(3, calls.get());
    }

    @Test void quoteIsComparedIgnoringWhitespace() {
        String spaced = VALID.replace("return <div", "return   <div");
        assertEquals(1, new LlmGateway(new StubLlmProvider("stub", r -> spaced), 0).ask(prompt).requests());
    }

    @Test void providerErrorsPropagate() {
        var disabled = LlmConfiguration.create(new LlmProperties("none", "m", "", java.net.URI.create("https://a.b"),
                java.time.Duration.ofSeconds(1), 0, java.time.Duration.ZERO, 64), MAPPER);
        var gateway = new LlmGateway(disabled, 2);
        assertFalse(gateway.available());
        assertEquals(LlmException.NOT_CONFIGURED, assertThrows(LlmException.class, () -> gateway.ask(prompt)).code());
    }
}
