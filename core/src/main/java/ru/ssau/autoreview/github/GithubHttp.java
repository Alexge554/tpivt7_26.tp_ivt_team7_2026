package ru.ssau.autoreview.github;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

/**
 * Общий HTTP-вызов GitHub REST API: таймауты запроса и всей операции, лимит размера ответа,
 * без редиректов. 404 от GitHub — {@code app_not_installed}, остальные сбои — {@code github_unavailable}.
 * Тела ответов GitHub и токены в ошибки не попадают.
 */
@Component
public class GithubHttp {
    private static final int MAX_RESPONSE_BYTES = 16 * 1024 * 1024;
    private final GithubProperties properties;
    private final ObjectMapper mapper;
    private final HttpClient http;

    public GithubHttp(GithubProperties properties, ObjectMapper mapper) {
        this.properties = properties;
        this.mapper = mapper;
        this.http = HttpClient.newBuilder().connectTimeout(properties.requestTimeout())
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    /** Момент, после которого операция завершается 502. */
    public long deadline() {
        return System.nanoTime() + properties.operationTimeout().toNanos();
    }

    public JsonNode get(String path, String token, long deadline) {
        return request("GET", path, token, null, deadline);
    }

    public JsonNode post(String path, String token, Object body, long deadline) {
        return request("POST", path, token, mapper.valueToTree(body), deadline);
    }

    /**
     * Проверка без тела ответа: 204 — {@code true}, 404 — {@code false}. Любой другой ответ, таймаут или
     * сетевая ошибка — {@code github_unavailable}, чтобы сбой GitHub не выглядел как отсутствие доступа.
     */
    public boolean exists(String path, String token, long deadline) {
        int status = send("GET", path, token, null, deadline).statusCode();
        if (status == 204) return true;
        if (status == 404) return false;
        throw GithubException.unavailable();
    }

    private JsonNode request(String method, String path, String token, JsonNode body, long deadline) {
        HttpResponse<byte[]> response = send(method, path, token, body, deadline);
        if (response.statusCode() == 404) throw GithubException.repositoryUnavailable();
        if (response.statusCode() != 200 && response.statusCode() != 201) throw GithubException.unavailable();
        try {
            JsonNode parsed = mapper.readTree(response.body());
            if (parsed == null) throw GithubException.unavailable();
            return parsed;
        } catch (IOException exception) {
            throw GithubException.unavailable();
        }
    }

    private HttpResponse<byte[]> send(String method, String path, String token, JsonNode body, long deadline) {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) throw GithubException.unavailable();
        Duration timeout = Duration.ofNanos(Math.min(remaining, properties.requestTimeout().toNanos()));
        String base = properties.apiBaseUrl().toString().replaceAll("/+$", "");
        CompletableFuture<HttpResponse<byte[]>> pending = null;
        try {
            var builder = HttpRequest.newBuilder(URI.create(base + path)).timeout(timeout)
                    .header("Accept", "application/vnd.github+json")
                    .header("Authorization", "Bearer " + token)
                    .header("X-GitHub-Api-Version", "2026-03-10")
                    .header("User-Agent", "autoreview");
            if (body == null) builder.GET();
            else builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofByteArray(mapper.writeValueAsBytes(body)));
            pending = http.sendAsync(builder.build(), info -> new LimitedResponseBody(MAX_RESPONSE_BYTES));
            HttpResponse<byte[]> response = pending.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
            if (System.nanoTime() > deadline) throw GithubException.unavailable();
            return response;
        } catch (InterruptedException exception) {
            if (pending != null) pending.cancel(true);
            Thread.currentThread().interrupt();
            throw GithubException.unavailable();
        } catch (TimeoutException | ExecutionException exception) {
            if (pending != null) pending.cancel(true);
            throw GithubException.unavailable();
        } catch (IOException | IllegalArgumentException exception) {
            throw GithubException.unavailable();
        }
    }

    public static String text(JsonNode object, String field) {
        JsonNode value = object.path(field);
        if (!value.isTextual() || value.textValue().isBlank()) throw GithubException.unavailable();
        return value.textValue();
    }

    public static long positiveId(JsonNode object, String field) {
        JsonNode value = object.path(field);
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.asLong() <= 0) {
            throw GithubException.unavailable();
        }
        return value.asLong();
    }
}
