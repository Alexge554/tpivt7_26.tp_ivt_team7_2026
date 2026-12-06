package ru.ssau.autoreview.llm.prompt;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;

/**
 * Проверка ответа модели по JSON-схеме (FR-23). Поддерживается подмножество JSON Schema, достаточное для
 * схем в {@code prompts/_schemas}: type, required, properties, additionalProperties: false, enum, minimum,
 * maximum, minLength, maxLength, items, maxItems.
 */
public final class JsonSchemaValidator {
    private JsonSchemaValidator() {}

    /** Список нарушений; пустой — ответ соответствует схеме. */
    public static List<String> validate(JsonNode value, JsonNode schema) {
        var errors = new ArrayList<String>();
        check(value, schema, "$", errors);
        return errors;
    }

    private static void check(JsonNode value, JsonNode schema, String path, List<String> errors) {
        String type = schema.path("type").asText("");
        if (!type.isEmpty() && !matches(value, type)) {
            errors.add(path + ": ожидается " + type);
            return;
        }
        if (schema.has("enum")) {
            boolean found = false;
            for (JsonNode option : schema.get("enum")) found |= option.equals(value);
            if (!found) errors.add(path + ": значение не из списка");
        }
        if (value.isNumber()) {
            if (schema.has("minimum") && value.asDouble() < schema.get("minimum").asDouble()) errors.add(path + ": меньше минимума");
            if (schema.has("maximum") && value.asDouble() > schema.get("maximum").asDouble()) errors.add(path + ": больше максимума");
        }
        if (value.isTextual()) {
            int length = value.asText().codePointCount(0, value.asText().length());
            if (schema.has("minLength") && length < schema.get("minLength").asInt()) errors.add(path + ": слишком короткая строка");
            if (schema.has("maxLength") && length > schema.get("maxLength").asInt()) errors.add(path + ": слишком длинная строка");
        }
        if (value.isArray()) {
            if (schema.has("minItems") && value.size() < schema.get("minItems").asInt()) errors.add(path + ": слишком мало элементов");
            if (schema.has("maxItems") && value.size() > schema.get("maxItems").asInt()) errors.add(path + ": слишком много элементов");
            if (schema.has("items")) {
                for (int i = 0; i < value.size(); i++) check(value.get(i), schema.get("items"), path + "[" + i + "]", errors);
            }
        }
        if (value.isObject()) {
            JsonNode properties = schema.path("properties");
            for (JsonNode required : schema.path("required")) {
                if (!value.has(required.asText()) || value.get(required.asText()).isNull()) {
                    errors.add(path + "." + required.asText() + ": обязательное поле");
                }
            }
            var names = value.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                if (properties.has(name)) check(value.get(name), properties.get(name), path + "." + name, errors);
                else if (schema.path("additionalProperties").isBoolean() && !schema.get("additionalProperties").asBoolean()) {
                    errors.add(path + "." + name + ": лишнее поле");
                }
            }
        }
    }

    private static boolean matches(JsonNode value, String type) {
        return switch (type) {
            case "object" -> value.isObject();
            case "array" -> value.isArray();
            case "string" -> value.isTextual();
            case "number" -> value.isNumber();
            case "integer" -> value.isIntegralNumber() || (value.isNumber() && value.asDouble() == Math.rint(value.asDouble()));
            case "boolean" -> value.isBoolean();
            default -> false;
        };
    }
}
