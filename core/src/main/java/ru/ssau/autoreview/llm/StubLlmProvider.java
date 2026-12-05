package ru.ssau.autoreview.llm;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Objects;
import java.util.function.Function;

/**
 * Заглушка вместо модели для тестов и CI: реальный провайдер там не вызывается (архитектура, раздел
 * «Взаимодействие с LLM»). Ответ задаётся функцией от запроса; по умолчанию — фиксированный JSON.
 */
public final class StubLlmProvider implements LlmProvider {
    public static final String DEFAULT_RESPONSE = "{\"stub\":true}";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final String model;
    private final Function<LlmRequest, String> answer;

    public StubLlmProvider(String model, Function<LlmRequest, String> answer) {
        this.model = Objects.requireNonNull(model);
        this.answer = Objects.requireNonNull(answer);
    }

    public StubLlmProvider() {
        this("stub", request -> DEFAULT_RESPONSE);
    }

    @Override public String name() { return "stub"; }
    @Override public String model() { return model; }
    @Override public String kind() { return "local"; }
    @Override public boolean available() { return true; }

    @Override
    public LlmResponse complete(LlmRequest request) {
        String text = answer.apply(Objects.requireNonNull(request));
        if (text == null || text.isBlank()) throw LlmException.invalid("Заглушка вернула пустой ответ");
        JsonNode json;
        try {
            json = MAPPER.readTree(text);
        } catch (JsonProcessingException exception) {
            throw LlmException.invalid("Заглушка вернула невалидный JSON");
        }
        if (json == null || !json.isObject()) throw LlmException.invalid("Заглушка вернула не JSON-объект");
        return new LlmResponse(json, model, 0, 0, 0, 1);
    }
}
