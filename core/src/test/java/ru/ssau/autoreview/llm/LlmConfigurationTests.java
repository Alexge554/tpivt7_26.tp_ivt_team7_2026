package ru.ssau.autoreview.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LlmConfigurationTests {
    static final ObjectMapper MAPPER = new ObjectMapper();

    static LlmProperties properties(String provider, String key, String url) {
        return new LlmProperties(provider, "deepseek-flash", key, URI.create(url), Duration.ofSeconds(30), 2,
                Duration.ofSeconds(1), 1024);
    }

    @Test void noneIsDisabledAndRefusesRequests() {
        LlmProvider provider = LlmConfiguration.create(properties("none", "", "https://api.deepseek.com"), MAPPER);
        assertFalse(provider.available());
        assertNull(provider.kind());
        assertEquals("disabled", provider.status().get("status"));
        var error = assertThrows(LlmException.class, () -> provider.complete(new LlmRequest("json", "x")));
        assertEquals(LlmException.NOT_CONFIGURED, error.code());
    }

    @Test void deepseekWithoutKeyStartsButIsNotConfigured() {
        LlmProvider provider = LlmConfiguration.create(properties("deepseek", " ", "https://api.deepseek.com"), MAPPER);
        assertEquals("deepseek", provider.name());
        assertFalse(provider.available());
        assertEquals("not_configured", provider.status().get("status"));
        assertFalse(provider.status().containsKey("model"));
    }

    @Test void deepseekWithKeyIsCloudProvider() {
        LlmProvider provider = LlmConfiguration.create(properties("DeepSeek", "sk-x", "https://api.deepseek.com"), MAPPER);
        assertInstanceOf(DeepSeekProvider.class, provider);
        assertEquals("cloud", provider.kind());
        assertEquals("configured", provider.status().get("status"));
        assertEquals("deepseek-flash", provider.status().get("model"));
        assertFalse(provider.status().toString().contains("sk-x"));
    }

    @Test void stubAnswersWithFixedJson() {
        LlmProvider provider = LlmConfiguration.create(properties("stub", "", "https://api.deepseek.com"), MAPPER);
        assertTrue(provider.available());
        assertTrue(provider.complete(new LlmRequest("json", "x")).json().path("stub").asBoolean());
    }

    @Test void stubCanBeProgrammedAndValidatesJson() {
        var stub = new StubLlmProvider("stub-model", request -> request.user().contains("bad") ? "not json" : "{\"verdict\":\"ok\"}");
        assertEquals("ok", stub.complete(new LlmRequest("json", "good")).json().path("verdict").asText());
        assertEquals(LlmException.INVALID_RESPONSE,
                assertThrows(LlmException.class, () -> stub.complete(new LlmRequest("json", "bad"))).code());
    }

    @Test void rejectsInvalidSettings() {
        assertThrows(IllegalArgumentException.class, () -> properties("openai", "", "https://api.deepseek.com"));
        assertThrows(IllegalArgumentException.class, () -> properties("deepseek", "k", "http://api.deepseek.com"));
        assertThrows(IllegalArgumentException.class, () -> properties("deepseek", "k", "https://user@api.deepseek.com"));
        assertThrows(IllegalArgumentException.class, () -> new LlmProperties("none", " ", "", URI.create("https://a.b"),
                Duration.ofSeconds(30), 2, Duration.ofSeconds(1), 1024));
        assertThrows(IllegalArgumentException.class, () -> new LlmProperties("none", "m", "", URI.create("https://a.b"),
                Duration.ZERO, 2, Duration.ofSeconds(1), 1024));
        assertThrows(IllegalArgumentException.class, () -> new LlmProperties("none", "m", "", URI.create("https://a.b"),
                Duration.ofSeconds(1), 9, Duration.ofSeconds(1), 1024));
    }

    @Test void propertiesDoNotPrintKey() {
        assertFalse(properties("deepseek", "sk-secret", "https://api.deepseek.com").toString().contains("sk-secret"));
    }

    @Test void requestRejectsEmptyPrompt() {
        assertThrows(IllegalArgumentException.class, () -> new LlmRequest(" ", ""));
        assertThrows(NullPointerException.class, () -> new LlmRequest(null, "x"));
    }
}
