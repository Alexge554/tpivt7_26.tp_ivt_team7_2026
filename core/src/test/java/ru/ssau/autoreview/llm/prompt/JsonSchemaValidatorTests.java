package ru.ssau.autoreview.llm.prompt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JsonSchemaValidatorTests {
    static final ObjectMapper MAPPER = new ObjectMapper();
    static final String SCHEMA = """
            {"type":"object","required":["verdict","confidence","quote"],"additionalProperties":false,
             "properties":{"verdict":{"type":"string","enum":["problem","not_problem"]},
                           "confidence":{"type":"number","minimum":0,"maximum":1},
                           "quote":{"type":"string","minLength":1,"maxLength":10},
                           "fields":{"type":"array","maxItems":2,"items":{"type":"string"}}}}""";

    static JsonNode json(String text) throws Exception { return MAPPER.readTree(text); }

    @Test void acceptsValidAnswer() throws Exception {
        assertTrue(JsonSchemaValidator.validate(json("{\"verdict\":\"problem\",\"confidence\":0.8,\"quote\":\"x = 1\"}"), json(SCHEMA)).isEmpty());
    }

    @Test void reportsEachViolation() throws Exception {
        var errors = JsonSchemaValidator.validate(json(
                "{\"verdict\":\"maybe\",\"confidence\":1.5,\"quote\":\"\",\"extra\":1,\"fields\":[\"a\",2,\"c\"]}"), json(SCHEMA));
        assertTrue(errors.contains("$.verdict: значение не из списка"));
        assertTrue(errors.contains("$.confidence: больше максимума"));
        assertTrue(errors.contains("$.quote: слишком короткая строка"));
        assertTrue(errors.contains("$.extra: лишнее поле"));
        assertTrue(errors.contains("$.fields: слишком много элементов"));
        assertTrue(errors.contains("$.fields[1]: ожидается string"));
    }

    @Test void requiredAndTypes() throws Exception {
        var errors = JsonSchemaValidator.validate(json("{\"verdict\":\"problem\",\"confidence\":\"high\",\"quote\":null}"), json(SCHEMA));
        assertTrue(errors.contains("$.confidence: ожидается number"));
        assertTrue(errors.contains("$.quote: обязательное поле"));
        assertEquals(java.util.List.of("$: ожидается object"), JsonSchemaValidator.validate(json("[1]"), json(SCHEMA)));
    }
}
