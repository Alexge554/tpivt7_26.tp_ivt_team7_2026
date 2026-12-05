package ru.ssau.autoreview.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * DeepSeek API в формате OpenAI: {@code POST /chat/completions}.
 *
 * <p>Режим thinking выключен, temperature 0, ответ в режиме JSON-объекта ({@code response_format}). В режиме
 * thinking DeepSeek игнорирует temperature, а ТЗ требует 0 (NFR-10). Таймаут запроса и до {@code maxRetries}
 * повторов с удваивающейся паузой при сетевой ошибке, таймауте, 429 и 5xx (NFR-02), а также при пустом,
 * обрезанном или невалидном JSON (FR-23). Ошибки 400, 401, 402, 403, 404, 422 не повторяются.
 *
 * <p>Ключ, промпт и текст ответа не попадают в исключения и логи.
 */
public final class DeepSeekProvider implements LlmProvider {
    /** Пауза перед повтором; в тестах подменяется, чтобы не ждать. */
    interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    private static final Logger log = LoggerFactory.getLogger(DeepSeekProvider.class);
    private static final int MAX_RESPONSE_CHARS = 4 * 1024 * 1024;
    private static final String JSON_HINT = "Отвечай только JSON-объектом.";

    private final LlmProperties properties;
    private final ObjectMapper mapper;
    private final HttpClient http;
    private final Sleeper sleeper;
    private final URI endpoint;

    public DeepSeekProvider(LlmProperties properties, ObjectMapper mapper) {
        this(properties, mapper, duration -> Thread.sleep(duration.toMillis()));
    }

    DeepSeekProvider(LlmProperties properties, ObjectMapper mapper, Sleeper sleeper) {
        if (properties.apiKey().isEmpty()) throw new IllegalArgumentException("LLM_API_KEY не задан");
        this.properties = properties;
        this.mapper = mapper;
        this.sleeper = sleeper;
        this.http = HttpClient.newBuilder().connectTimeout(properties.requestTimeout())
                .followRedirects(HttpClient.Redirect.NEVER).build();
        String base = properties.baseUrl().toString();
        this.endpoint = URI.create((base.endsWith("/") ? base : base + "/") + "chat/completions");
    }

    @Override public String name() { return "deepseek"; }
    @Override public String model() { return properties.model(); }
    @Override public String kind() { return "cloud"; }
    @Override public boolean available() { return true; }

    @Override
    public LlmResponse complete(LlmRequest request) {
        String body = body(request);
        LlmException last = null;
        int attempts = properties.maxRetries() + 1;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            if (attempt > 1) pause(attempt - 1);
            try {
                return send(body, attempt);
            } catch (LlmException exception) {
                if (!exception.retryable()) throw exception;
                last = exception;
                log.warn("DeepSeek attempt {}/{} failed: {}", attempt, attempts, exception.code());
            }
        }
        throw last;
    }

    String body(LlmRequest request) {
        String system = request.system();
        String all = (system + "\n" + request.user()).toLowerCase(Locale.ROOT);
        // Режим JSON у DeepSeek требует упоминания json в промпте.
        if (!all.contains("json")) system = system.isBlank() ? JSON_HINT : system + "\n" + JSON_HINT;
        ObjectNode root = mapper.createObjectNode();
        root.put("model", properties.model());
        var messages = root.putArray("messages");
        if (!system.isBlank()) messages.addObject().put("role", "system").put("content", system);
        messages.addObject().put("role", "user").put("content", request.user());
        root.put("temperature", 0);
        root.put("max_tokens", request.maxTokens() > 0 ? request.maxTokens() : properties.maxOutputTokens());
        root.put("stream", false);
        root.putObject("response_format").put("type", "json_object");
        root.putObject("thinking").put("type", "disabled");
        return root.toString();
    }

    private LlmResponse send(String body, int attempt) {
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(properties.requestTimeout())
                .header("Authorization", "Bearer " + properties.apiKey())
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (HttpTimeoutException exception) {
            throw LlmException.unavailable("DeepSeek не ответил за " + properties.requestTimeout().toSeconds() + " с");
        } catch (IOException exception) {
            throw LlmException.unavailable("DeepSeek недоступен: сетевая ошибка");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new LlmException(LlmException.UNAVAILABLE, "Запрос к DeepSeek прерван", false);
        }
        int status = response.statusCode();
        if (status != 200) throw httpError(status);
        String text = response.body();
        if (text == null || text.length() > MAX_RESPONSE_CHARS) throw LlmException.invalid("Слишком большой ответ DeepSeek");
        return parse(text, attempt);
    }

    private LlmException httpError(int status) {
        return switch (status) {
            case 401, 403 -> new LlmException(LlmException.AUTH, "DeepSeek не принял ключ API (" + status + ")", false);
            case 402 -> new LlmException(LlmException.BALANCE, "На счёте DeepSeek закончились средства", false);
            case 400, 404, 422 -> new LlmException(LlmException.REJECTED, "DeepSeek отклонил запрос (" + status + ")", false);
            case 429 -> LlmException.unavailable("DeepSeek ограничил частоту запросов (429)");
            default -> status >= 500
                    ? LlmException.unavailable("DeepSeek вернул ошибку " + status)
                    : new LlmException(LlmException.REJECTED, "Неожиданный ответ DeepSeek (" + status + ")", false);
        };
    }

    private LlmResponse parse(String text, int attempt) {
        JsonNode root;
        try {
            root = mapper.readTree(text);
        } catch (IOException exception) {
            throw LlmException.invalid("DeepSeek вернул не JSON");
        }
        JsonNode choice = root == null ? null : root.path("choices").path(0);
        if (choice == null || choice.isMissingNode()) throw LlmException.invalid("В ответе DeepSeek нет choices");
        if ("length".equals(choice.path("finish_reason").asText())) {
            throw LlmException.invalid("Ответ DeepSeek обрезан по max_tokens");
        }
        String content = choice.path("message").path("content").asText("");
        // В режиме JSON невалидный вывод заменяется пробелами: content может быть пустым при finish_reason=stop.
        if (content.isBlank()) throw LlmException.invalid("DeepSeek вернул пустой ответ");
        JsonNode json;
        try {
            json = mapper.readTree(content);
        } catch (IOException exception) {
            throw LlmException.invalid("Ответ DeepSeek не является JSON");
        }
        if (json == null || !json.isObject()) throw LlmException.invalid("Ответ DeepSeek не является JSON-объектом");
        JsonNode usage = root.path("usage");
        String model = root.path("model").asText(properties.model());
        return new LlmResponse(json, model.isBlank() ? properties.model() : model,
                usage.path("prompt_tokens").asInt(0), usage.path("completion_tokens").asInt(0),
                usage.path("prompt_cache_hit_tokens").asInt(0), attempt);
    }

    private void pause(int retry) {
        Duration delay = properties.retryBackoff().multipliedBy(1L << Math.min(retry - 1, 5));
        try {
            sleeper.sleep(delay);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new LlmException(LlmException.UNAVAILABLE, "Запрос к DeepSeek прерван", false);
        }
    }
}
