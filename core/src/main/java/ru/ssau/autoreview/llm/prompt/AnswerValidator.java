package ru.ssau.autoreview.llm.prompt;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;

/**
 * Проверка ответа модели: соответствие JSON-схеме (FR-23) и цитаты (FR-24). Цитата должна дословно найтись в
 * коде, который видела модель (после маскировки); различия в пробелах и отступах не учитываются.
 */
public final class AnswerValidator {
    /** Поля ответа, в которых модель цитирует код. */
    static final List<String> QUOTE_FIELDS = List.of("quote", "evidence");

    private AnswerValidator() {}

    public static List<String> validate(JsonNode answer, PromptBuilder.Prepared prompt) {
        var errors = new ArrayList<>(JsonSchemaValidator.validate(answer, prompt.template().schema()));
        if (!errors.isEmpty()) return errors;
        String code = normalize(prompt.maskedSource());
        for (String field : QUOTE_FIELDS) {
            JsonNode value = answer.get(field);
            if (value == null) continue;
            if (value.isArray()) {
                for (JsonNode item : value) checkQuote(item.asText(), code, field, errors);
            } else {
                checkQuote(value.asText(), code, field, errors);
            }
        }
        return errors;
    }

    private static void checkQuote(String quote, String code, String field, List<String> errors) {
        String normalized = normalize(quote);
        if (normalized.isEmpty()) return; // обязательность пустой цитаты задаёт схема
        if (!code.contains(normalized)) errors.add("$." + field + ": цитаты нет в коде");
    }

    static String normalize(String text) {
        return text.replaceAll("\\s+", " ").strip();
    }
}
