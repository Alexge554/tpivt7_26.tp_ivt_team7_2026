package ru.ssau.autoreview.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** DeepSeek на локальном HTTP-сервере: формат запроса, разбор ответа, повторы и ошибки без сети и ключа. */
class DeepSeekProviderTests {
    static final String KEY = "sk-test-secret-key";
    static final ObjectMapper MAPPER = new ObjectMapper();

    record Reply(int status, String body, long delayMillis) {}

    HttpServer server;
    final ConcurrentLinkedQueue<Reply> replies = new ConcurrentLinkedQueue<>();
    final List<JsonNode> bodies = new ArrayList<>();
    final List<String> authorizations = new ArrayList<>();
    final AtomicInteger calls = new AtomicInteger();
    final List<Duration> pauses = new ArrayList<>();

    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            calls.incrementAndGet();
            synchronized (bodies) {
                bodies.add(MAPPER.readTree(exchange.getRequestBody().readAllBytes()));
                authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
            }
            Reply reply = replies.poll();
            if (reply == null) reply = new Reply(500, "{}", 0);
            try { Thread.sleep(reply.delayMillis()); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(reply.status(), bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach void stop() { server.stop(0); }

    DeepSeekProvider provider(Duration timeout, int retries) {
        var properties = new LlmProperties("deepseek", "deepseek-flash", KEY,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), timeout, retries, Duration.ofSeconds(1), 512);
        return new DeepSeekProvider(properties, MAPPER, pauses::add);
    }

    DeepSeekProvider provider() { return provider(Duration.ofSeconds(5), 2); }

    static String ok(String content, String finish) {
        var root = MAPPER.createObjectNode();
        root.put("model", "deepseek-flash-1017");
        var choice = root.putArray("choices").addObject();
        choice.put("finish_reason", finish);
        choice.putObject("message").put("role", "assistant").put("content", content);
        root.putObject("usage").put("prompt_tokens", 120).put("completion_tokens", 15).put("prompt_cache_hit_tokens", 64);
        return root.toString();
    }

    static String ok(String content) { return ok(content, "stop"); }

    static final LlmRequest REQUEST = new LlmRequest("Ты ревьюер. Ответ в формате JSON.", "Код: <code>x</code>");

    @Test void sendsDeterministicJsonRequestAndParsesResponse() {
        replies.add(new Reply(200, ok("{\"verdict\":\"problem\",\"confidence\":0.9}"), 0));

        LlmResponse response = provider().complete(REQUEST);

        assertEquals("problem", response.json().path("verdict").asText());
        assertEquals(0.9, response.json().path("confidence").asDouble());
        assertEquals("deepseek-flash-1017", response.model());
        assertEquals(120, response.promptTokens());
        assertEquals(15, response.completionTokens());
        assertEquals(64, response.cachedTokens());
        assertEquals(1, response.attempts());

        JsonNode body = bodies.getFirst();
        assertEquals("deepseek-flash", body.path("model").asText());
        assertEquals(0, body.path("temperature").asInt());
        assertEquals("json_object", body.path("response_format").path("type").asText());
        assertEquals("disabled", body.path("thinking").path("type").asText());
        assertFalse(body.path("stream").asBoolean());
        assertEquals(512, body.path("max_tokens").asInt());
        assertEquals("system", body.path("messages").path(0).path("role").asText());
        assertEquals("user", body.path("messages").path(1).path("role").asText());
        assertEquals("Bearer " + KEY, authorizations.getFirst());
        assertTrue(pauses.isEmpty());
    }

    @Test void addsJsonHintWhenPromptDoesNotMentionJson() {
        replies.add(new Reply(200, ok("{}"), 0));
        provider().complete(new LlmRequest("Ты ревьюер.", "Оцени код", 64));
        JsonNode body = bodies.getFirst();
        assertTrue(body.path("messages").path(0).path("content").asText().contains("JSON"));
        assertEquals(64, body.path("max_tokens").asInt());
    }

    @Test void retriesServerErrorsWithGrowingPause() {
        replies.add(new Reply(500, "{}", 0));
        replies.add(new Reply(503, "", 0));
        replies.add(new Reply(200, ok("{\"verdict\":\"ok\"}"), 0));

        LlmResponse response = provider().complete(REQUEST);

        assertEquals(3, calls.get());
        assertEquals(3, response.attempts());
        assertEquals(List.of(Duration.ofSeconds(1), Duration.ofSeconds(2)), pauses);
    }

    @Test void retriesBlankAndInvalidJsonContent() {
        replies.add(new Reply(200, ok("   "), 0));
        replies.add(new Reply(200, ok("{\"verdict\": "), 0));
        replies.add(new Reply(200, ok("{\"verdict\":\"ok\"}"), 0));
        assertEquals("ok", provider().complete(REQUEST).json().path("verdict").asText());
        assertEquals(3, calls.get());
    }

    @Test void invalidResponseAfterAllRetries() {
        for (int i = 0; i < 3; i++) replies.add(new Reply(200, ok("{\"a\":1", "length"), 0));
        var error = assertThrows(LlmException.class, () -> provider().complete(REQUEST));
        assertEquals(LlmException.INVALID_RESPONSE, error.code());
        assertEquals(3, calls.get());
    }

    @Test void arrayIsNotAcceptedAsAnswer() {
        replies.add(new Reply(200, ok("[1,2]"), 0));
        var error = assertThrows(LlmException.class, () -> provider(Duration.ofSeconds(5), 0).complete(REQUEST));
        assertEquals(LlmException.INVALID_RESPONSE, error.code());
    }

    @Test void authAndBalanceErrorsAreNotRetried() {
        replies.add(new Reply(401, "{\"error\":{\"message\":\"Authentication Fails\"}}", 0));
        var auth = assertThrows(LlmException.class, () -> provider().complete(REQUEST));
        assertEquals(LlmException.AUTH, auth.code());
        assertEquals(1, calls.get());

        replies.add(new Reply(402, "{}", 0));
        var balance = assertThrows(LlmException.class, () -> provider().complete(REQUEST));
        assertEquals(LlmException.BALANCE, balance.code());
        assertEquals(2, calls.get());

        replies.add(new Reply(422, "{}", 0));
        assertEquals(LlmException.REJECTED, assertThrows(LlmException.class, () -> provider().complete(REQUEST)).code());
        assertTrue(pauses.isEmpty());
    }

    @Test void rateLimitIsRetriedThenReportedUnavailable() {
        for (int i = 0; i < 3; i++) replies.add(new Reply(429, "{}", 0));
        var error = assertThrows(LlmException.class, () -> provider().complete(REQUEST));
        assertEquals(LlmException.UNAVAILABLE, error.code());
        assertEquals(3, calls.get());
    }

    @Test void timeoutIsReportedUnavailable() {
        replies.add(new Reply(200, ok("{}"), 1500));
        var error = assertThrows(LlmException.class, () -> provider(Duration.ofMillis(300), 0).complete(REQUEST));
        assertEquals(LlmException.UNAVAILABLE, error.code());
    }

    @Test void errorsDoNotLeakKeyOrPrompt() {
        replies.add(new Reply(401, "{\"error\":\"" + KEY + "\"}", 0));
        var error = assertThrows(LlmException.class, () -> provider().complete(REQUEST));
        assertFalse(error.getMessage().contains(KEY));
        assertFalse(error.getMessage().contains("<code>"));
        assertFalse(REQUEST.toString().contains("<code>"));
    }

    @Test void requiresKey() {
        var properties = new LlmProperties("deepseek", "deepseek-flash", "", URI.create("https://api.deepseek.com"),
                Duration.ofSeconds(30), 2, Duration.ofSeconds(1), 1024);
        assertThrows(IllegalArgumentException.class, () -> new DeepSeekProvider(properties, MAPPER));
    }
}
