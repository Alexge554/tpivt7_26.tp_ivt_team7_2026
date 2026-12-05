package ru.ssau.autoreview.llm;

import java.util.Objects;

/**
 * Запрос к модели. Ответ всегда ожидается JSON-объектом (FR-23), поэтому промпт должен описывать его схему.
 *
 * @param system    инструкции (системное сообщение)
 * @param user      данные запроса: описание правила, контекст, код в разделителях
 * @param maxTokens предел длины ответа; 0 — значение из настроек
 */
public record LlmRequest(String system, String user, int maxTokens) {
    public LlmRequest {
        Objects.requireNonNull(system, "system");
        Objects.requireNonNull(user, "user");
        if (system.isBlank() && user.isBlank()) throw new IllegalArgumentException("Пустой запрос к LLM");
        if (maxTokens < 0) throw new IllegalArgumentException("maxTokens < 0");
    }

    public LlmRequest(String system, String user) {
        this(system, user, 0);
    }

    /** Без текста промпта: он может содержать код пользователя. */
    @Override
    public String toString() {
        return "LlmRequest[systemChars=" + system.length() + ", userChars=" + user.length() + "]";
    }
}
