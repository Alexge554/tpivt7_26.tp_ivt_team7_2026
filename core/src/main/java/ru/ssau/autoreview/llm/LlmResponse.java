package ru.ssau.autoreview.llm;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Objects;

/**
 * Ответ модели.
 *
 * @param json             разобранный JSON-объект из ответа
 * @param model            модель (и версия), которую вернул провайдер; записывается в метаданные анализа (NFR-10)
 * @param promptTokens     входные токены
 * @param completionTokens выходные токены
 * @param cachedTokens     входные токены, попавшие в кэш провайдера
 * @param attempts         число сделанных попыток (1 — без повторов)
 */
public record LlmResponse(JsonNode json, String model, int promptTokens, int completionTokens, int cachedTokens,
        int attempts) {
    public LlmResponse {
        Objects.requireNonNull(json, "json");
        if (!json.isObject()) throw new IllegalArgumentException("Ответ LLM должен быть JSON-объектом");
        Objects.requireNonNull(model, "model");
    }
}
