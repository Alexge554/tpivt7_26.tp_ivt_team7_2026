package ru.ssau.autoreview.service;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.fasterxml.jackson.databind.JsonNode;
import ru.ssau.autoreview.entity.Rule;
import ru.ssau.autoreview.entity.enums.CheckType;

/**
 * Проверенный снимок {@code settings} запуска. В MVP разрешён только ключ {@code rules}:
 * {@code {"rules":{"SEC-005":{"enabled":false}}}}. Пустые настройки — все статические правила каталога.
 * LLM-правила включить нельзя, хотя бы одно статическое правило должно остаться включённым.
 *
 * @param settings     то, что сохраняется в {@code analyses.settings}
 * @param enabledRules включённые статические правила
 * @param disabledRules выключенные статические правила
 * @param llmRules     LLM-правила, которые в MVP не выполняются
 */
public record AnalysisLaunchSettings(Map<String, Object> settings, Set<String> enabledRules,
        List<String> disabledRules, List<String> llmRules) {

    public static AnalysisLaunchSettings parse(JsonNode settings, List<Rule> catalogue) {
        var fields = new ArrayList<Map<String, String>>();
        var overrides = new LinkedHashMap<String, Boolean>();
        if (settings != null && !settings.isNull() && !settings.isMissingNode()) {
            if (!settings.isObject()) {
                throw AnalysisLaunchException.invalid(List.of(AnalysisLaunchException.field(
                        "settings", "invalid_type", "Настройки должны быть объектом")));
            }
            for (Iterator<String> names = settings.fieldNames(); names.hasNext(); ) {
                String name = names.next();
                if (!"rules".equals(name)) fields.add(AnalysisLaunchException.field("settings." + name,
                        "unknown_field", "В MVP поддерживается только settings.rules"));
            }
            JsonNode rules = settings.path("rules");
            if (!rules.isMissingNode() && !rules.isNull()) {
                if (!rules.isObject()) {
                    fields.add(AnalysisLaunchException.field("settings.rules", "invalid_type",
                            "settings.rules должен быть объектом"));
                } else {
                    readOverrides(rules, catalogue, fields, overrides);
                }
            }
        }

        var enabled = new LinkedHashSet<String>();
        var disabled = new ArrayList<String>();
        var llm = new ArrayList<String>();
        for (Rule rule : catalogue) {
            if (rule.getCheckType() != CheckType.STATIC) {
                llm.add(rule.getId());
                if (Boolean.TRUE.equals(overrides.get(rule.getId()))) {
                    fields.add(AnalysisLaunchException.field("settings.rules." + rule.getId() + ".enabled",
                            "llm_unavailable", "LLM-правила в MVP не выполняются"));
                }
            } else if (Boolean.FALSE.equals(overrides.get(rule.getId()))) {
                disabled.add(rule.getId());
            } else {
                enabled.add(rule.getId());
            }
        }
        if (fields.isEmpty() && enabled.isEmpty()) {
            fields.add(AnalysisLaunchException.field("settings.rules", "no_rules_enabled",
                    "Включите хотя бы одно статическое правило"));
        }
        if (!fields.isEmpty()) throw AnalysisLaunchException.invalid(fields);

        var saved = new LinkedHashMap<String, Object>();
        overrides.forEach((id, value) -> saved.put(id, Map.of("enabled", value)));
        return new AnalysisLaunchSettings(Map.of("rules", Map.copyOf(saved)), Set.copyOf(enabled),
                List.copyOf(disabled), List.copyOf(llm));
    }

    private static void readOverrides(JsonNode rules, List<Rule> catalogue, List<Map<String, String>> fields,
            Map<String, Boolean> overrides) {
        Set<String> known = new LinkedHashSet<>();
        catalogue.forEach(rule -> known.add(rule.getId()));
        for (Iterator<Map.Entry<String, JsonNode>> it = rules.fields(); it.hasNext(); ) {
            var entry = it.next();
            String id = entry.getKey();
            String path = "settings.rules." + id;
            if (!known.contains(id)) {
                fields.add(AnalysisLaunchException.field(path, "unknown_rule", "Правило не найдено в каталоге"));
                continue;
            }
            JsonNode value = entry.getValue();
            if (!value.isObject()) {
                fields.add(AnalysisLaunchException.field(path, "invalid_type", "Ожидается объект {\"enabled\": true|false}"));
                continue;
            }
            for (Iterator<String> names = value.fieldNames(); names.hasNext(); ) {
                String name = names.next();
                if (!"enabled".equals(name)) fields.add(AnalysisLaunchException.field(path + "." + name,
                        "unknown_field", "В MVP поддерживается только enabled"));
            }
            JsonNode enabled = value.path("enabled");
            if (!enabled.isBoolean()) {
                fields.add(AnalysisLaunchException.field(path + ".enabled",
                        enabled.isMissingNode() ? "required" : "invalid_type", "Укажите true или false"));
                continue;
            }
            overrides.put(id, enabled.booleanValue());
        }
    }
}
