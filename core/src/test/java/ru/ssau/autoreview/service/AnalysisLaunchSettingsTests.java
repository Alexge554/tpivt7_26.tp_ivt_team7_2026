package ru.ssau.autoreview.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import ru.ssau.autoreview.entity.Rule;
import ru.ssau.autoreview.entity.enums.CheckType;
import ru.ssau.autoreview.entity.enums.RuleCategory;
import static org.junit.jupiter.api.Assertions.*;

class AnalysisLaunchSettingsTests {
    private final ObjectMapper mapper = new ObjectMapper();
    private final List<Rule> catalogue = List.of(
            rule("REL-001", RuleCategory.Reliability, CheckType.STATIC),
            rule("REL-002", RuleCategory.Reliability, CheckType.LLM),
            rule("SEC-001", RuleCategory.Security, CheckType.STATIC),
            rule("SEC-005", RuleCategory.Security, CheckType.STATIC));

    @Test void emptySettingsEnableEveryStaticRule() throws Exception {
        for (JsonNode settings : new JsonNode[] {null, json("null"), json("{}"), json("{\"rules\":{}}")}) {
            var launch = AnalysisLaunchSettings.parse(settings, catalogue);
            assertEquals(Set.of("REL-001", "SEC-001", "SEC-005"), launch.enabledRules());
            assertEquals(List.of(), launch.disabledRules());
            assertEquals(List.of("REL-002"), launch.llmRules());
            assertEquals(Map.of("rules", Map.of()), launch.settings());
        }
    }

    @Test void disabledRulesAreSavedAsSnapshot() throws Exception {
        var launch = AnalysisLaunchSettings.parse(json("{\"rules\":{\"SEC-005\":{\"enabled\":false},"
                + "\"SEC-001\":{\"enabled\":true},\"REL-002\":{\"enabled\":false}}}"), catalogue);
        assertEquals(Set.of("REL-001", "SEC-001"), launch.enabledRules());
        assertEquals(List.of("SEC-005"), launch.disabledRules());
        assertEquals(Map.of("enabled", false), ((Map<?, ?>) launch.settings().get("rules")).get("SEC-005"));
    }

    @Test void rejectsUnknownKeysRulesAndTypes() throws Exception {
        assertPaths("{\"profile\":{}}", "settings.profile");
        assertPaths("{\"llm\":{\"enabled\":true}}", "settings.llm.enabled");
        assertPaths("{\"llm\":true}", "settings.llm");
        assertPaths("{\"llm\":{\"enabled\":\"yes\"}}", "settings.llm.enabled");
        assertPaths("{\"llm\":{\"min_confidence\":2}}", "settings.llm.min_confidence");
        assertPaths("{\"llm\":{\"model\":\"x\"}}", "settings.llm.model");
        assertPaths("{\"rules\":{\"XXX-001\":{\"enabled\":false}}}", "settings.rules.XXX-001");
        assertPaths("{\"rules\":{\"SEC-001\":false}}", "settings.rules.SEC-001");
        assertPaths("{\"rules\":{\"SEC-001\":{\"enabled\":\"no\"}}}", "settings.rules.SEC-001.enabled");
        assertPaths("{\"rules\":{\"SEC-001\":{\"enabled\":false,\"severity\":\"LOW\"}}}", "settings.rules.SEC-001.severity");
        assertPaths("{\"rules\":[]}", "settings.rules");
        assertPaths("\"all\"", "settings");
    }

    @Test void llmRuleCannotBeEnabled() throws Exception {
        var error = assertPaths("{\"rules\":{\"REL-002\":{\"enabled\":true}}}", "settings.rules.REL-002.enabled");
        assertEquals("llm_unavailable", fields(error).getFirst().get("code"));
    }

    static final AnalysisLaunchSettings.LlmAvailability CLOUD = new AnalysisLaunchSettings.LlmAvailability(true, "cloud");

    @Test void llmIsOffByDefault() throws Exception {
        var launch = AnalysisLaunchSettings.parse(json("{}"), catalogue, CLOUD);
        assertFalse(launch.llm().enabled());
        assertEquals(List.of("REL-002"), launch.llmRules());
        assertFalse(launch.settings().containsKey("llm"));
    }

    @Test void cloudLlmRequiresConsent() throws Exception {
        var error = assertThrows(AnalysisLaunchException.class,
                () -> AnalysisLaunchSettings.parse(json("{\"llm\":{\"enabled\":true}}"), catalogue, CLOUD));
        assertEquals("settings.llm.consent", fields(error).getFirst().get("path"));
        assertEquals("consent_required", fields(error).getFirst().get("code"));
    }

    @Test void unavailableLlmIsRejected() throws Exception {
        var error = assertThrows(AnalysisLaunchException.class, () -> AnalysisLaunchSettings.parse(
                json("{\"llm\":{\"enabled\":true,\"consent\":true}}"), catalogue, AnalysisLaunchSettings.LlmAvailability.NONE));
        assertEquals("llm_unavailable", fields(error).getFirst().get("code"));
    }

    @Test void enabledLlmRunsLlmRulesAndKeepsSnapshot() throws Exception {
        var launch = AnalysisLaunchSettings.parse(
                json("{\"llm\":{\"enabled\":true,\"consent\":true,\"min_confidence\":0.7}}"), catalogue, CLOUD);
        assertEquals(new AnalysisLaunchSettings.Llm(true, true, "cloud"), launch.llm());
        assertEquals(Set.of("REL-001", "REL-002", "SEC-001", "SEC-005"), launch.enabledRules());
        assertEquals(List.of(), launch.llmRules());
        var llm = (Map<?, ?>) launch.settings().get("llm");
        assertEquals(true, llm.get("enabled"));
        assertEquals(true, llm.get("consent"));
        assertEquals(0, new java.math.BigDecimal("0.7").compareTo((java.math.BigDecimal) llm.get("min_confidence")));
    }

    @Test void llmRuleCanBeDisabledWithLlmOn() throws Exception {
        var launch = AnalysisLaunchSettings.parse(json("{\"llm\":{\"enabled\":true,\"consent\":true},"
                + "\"rules\":{\"REL-002\":{\"enabled\":false}}}"), catalogue, CLOUD);
        assertEquals(List.of("REL-002"), launch.disabledRules());
        assertFalse(launch.enabledRules().contains("REL-002"));
    }

    @Test void localLlmDoesNotNeedConsent() throws Exception {
        var launch = AnalysisLaunchSettings.parse(json("{\"llm\":{\"enabled\":true}}"), catalogue,
                new AnalysisLaunchSettings.LlmAvailability(true, "local"));
        assertTrue(launch.llm().enabled());
        assertFalse(launch.llm().consent());
    }

    @Test void onlyLlmRuleIsNotEnough() throws Exception {
        var error = assertThrows(AnalysisLaunchException.class, () -> AnalysisLaunchSettings.parse(json(
                "{\"llm\":{\"enabled\":true,\"consent\":true},\"rules\":{\"REL-001\":{\"enabled\":false},"
                + "\"SEC-001\":{\"enabled\":false},\"SEC-005\":{\"enabled\":false}}}"), catalogue, CLOUD));
        assertEquals("no_rules_enabled", fields(error).getFirst().get("code"));
    }

    @Test void atLeastOneStaticRuleMustStayEnabled() throws Exception {
        var error = assertPaths("{\"rules\":{\"REL-001\":{\"enabled\":false},\"SEC-001\":{\"enabled\":false},"
                + "\"SEC-005\":{\"enabled\":false}}}", "settings.rules");
        assertEquals("no_rules_enabled", fields(error).getFirst().get("code"));
    }

    private AnalysisLaunchException assertPaths(String settings, String path) throws Exception {
        var error = assertThrows(AnalysisLaunchException.class, () -> AnalysisLaunchSettings.parse(json(settings), catalogue));
        assertEquals(422, error.status());
        assertEquals("validation_error", error.code());
        assertEquals(path, fields(error).getFirst().get("path"));
        return error;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, String>> fields(AnalysisLaunchException error) {
        return (List<Map<String, String>>) error.details().get("fields");
    }

    private JsonNode json(String text) throws Exception {
        return mapper.readTree(text);
    }

    static Rule rule(String id, RuleCategory category, CheckType type) {
        var rule = BeanUtils.instantiateClass(Rule.class);
        rule.setId(id); rule.setTitle(id); rule.setCategory(category); rule.setCheckType(type);
        return rule;
    }
}
