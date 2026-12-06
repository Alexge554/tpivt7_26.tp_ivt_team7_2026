package ru.ssau.autoreview.llm.prompt;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PromptCatalogTests {
    static final ObjectMapper MAPPER = new ObjectMapper();

    @Test void shippedPromptsExistForFirstRules() {
        var catalog = new PromptCatalog(MAPPER);
        for (String rule : new String[] {"SEC-002", "SEC-004", "REL-004"}) {
            var template = catalog.find(rule, "verify").orElseThrow();
            assertFalse(template.task().isBlank());
            assertEquals("object", template.schema().path("type").asText());
        }
        for (String rule : new String[] {"REL-002", "SEC-003"}) {
            var template = catalog.find(rule, "llm_rule").orElseThrow();
            assertTrue(template.schema().path("required").toString().contains("evidence"), rule + ": своя схема ответа");
        }
        assertTrue(catalog.system().contains("недоверенные данные"));
        assertEquals("system.v1", catalog.systemVersionTag());
    }

    @Test void picksHighestVersion() {
        var catalog = new PromptCatalog(MAPPER, "prompts-test");
        var template = catalog.find("SEC-002", "verify").orElseThrow();
        assertEquals(3, template.version());
        assertEquals("Задача v3", template.task());
        assertEquals("system.v2", catalog.systemVersionTag());
    }

    @Test void missingPromptIsEmptyAndBadIdsRejected() {
        var catalog = new PromptCatalog(MAPPER);
        assertTrue(catalog.find("PERF-001", "verify").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> catalog.find("../SEC-002", "verify"));
        assertThrows(IllegalArgumentException.class, () -> catalog.find("SEC-002", "other"));
    }
}
