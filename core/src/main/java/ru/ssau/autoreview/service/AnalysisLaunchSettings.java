package ru.ssau.autoreview.service;

import java.math.BigDecimal;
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
 * Проверенный снимок {@code settings} запуска: {@code rules} и {@code llm}:
 * {@code {"rules":{"SEC-005":{"enabled":false}}, "llm":{"enabled":true,"consent":true}}}. Пустые настройки —
 * все статические правила каталога, LLM выключена. Хотя бы одно статическое правило должно остаться включённым.
 *
 * <p>{@code llm.enabled} — проверки с помощью LLM (подтверждение замечаний, LLM-правила). Для облачного
 * провайдера обязательно {@code llm.consent: true} — согласие на передачу фрагментов кода (ограничение БД
 * ck_analyses_llm_consent). {@code llm.min_confidence} — порог показа замечаний в отчёте, по умолчанию 0.6.
 * LLM-правила можно включить только вместе с {@code llm.enabled}.
 *
 * @param settings      то, что сохраняется в {@code analyses.settings}
 * @param enabledRules  включённые правила: статические и, если LLM включена, LLM-правила
 * @param disabledRules выключенные правила
 * @param llmRules      LLM-правила, которые не выполняются, потому что LLM выключена
 * @param llm           режим LLM для анализа
 */
public record AnalysisLaunchSettings(Map<String, Object> settings, Set<String> enabledRules,
        List<String> disabledRules, List<String> llmRules, Llm llm) {

    /**
     * @param enabled      проверки с LLM включены
     * @param consent      пользователь согласился на передачу кода провайдеру
     * @param providerKind cloud или local; null, если LLM выключена
     */
    public record Llm(boolean enabled, boolean consent, String providerKind) {
        public static final Llm OFF = new Llm(false, false, null);
    }

    /** Доступность LLM на сервере при запуске. */
    public record LlmAvailability(boolean available, String providerKind) {
        public static final LlmAvailability NONE = new LlmAvailability(false, null);
    }

    public AnalysisLaunchSettings(Map<String, Object> settings, Set<String> enabledRules,
            List<String> disabledRules, List<String> llmRules) {
        this(settings, enabledRules, disabledRules, llmRules, Llm.OFF);
    }

    public static AnalysisLaunchSettings parse(JsonNode settings, List<Rule> catalogue) {
        return parse(settings, catalogue, LlmAvailability.NONE);
    }

    public static AnalysisLaunchSettings parse(JsonNode settings, List<Rule> catalogue, LlmAvailability availability) {
        var fields = new ArrayList<Map<String, String>>();
        var overrides = new LinkedHashMap<String, Boolean>();
        var llmSettings = new LinkedHashMap<String, Object>();
        if (settings != null && !settings.isNull() && !settings.isMissingNode()) {
            if (!settings.isObject()) {
                throw AnalysisLaunchException.invalid(List.of(AnalysisLaunchException.field(
                        "settings", "invalid_type", "Настройки должны быть объектом")));
            }
            for (Iterator<String> names = settings.fieldNames(); names.hasNext(); ) {
                String name = names.next();
                if (!"rules".equals(name) && !"llm".equals(name)) fields.add(AnalysisLaunchException.field("settings." + name,
                        "unknown_field", "Поддерживаются только settings.rules и settings.llm"));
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
            readLlm(settings.path("llm"), fields, llmSettings);
        }
        boolean llmOn = Boolean.TRUE.equals(llmSettings.get("enabled"));
        if (llmOn && !availability.available()) {
            fields.add(AnalysisLaunchException.field("settings.llm.enabled", "llm_unavailable",
                    "Проверки с помощью LLM на сервере не настроены"));
        } else if (llmOn && "cloud".equals(availability.providerKind()) && !Boolean.TRUE.equals(llmSettings.get("consent"))) {
            fields.add(AnalysisLaunchException.field("settings.llm.consent", "consent_required",
                    "Подтвердите согласие на передачу фрагментов кода внешнему провайдеру LLM"));
        }

        var enabled = new LinkedHashSet<String>();
        var disabled = new ArrayList<String>();
        var llm = new ArrayList<String>();
        for (Rule rule : catalogue) {
            if (rule.getCheckType() != CheckType.STATIC) {
                if (llmOn) {
                    if (Boolean.FALSE.equals(overrides.get(rule.getId()))) disabled.add(rule.getId());
                    else enabled.add(rule.getId());
                } else {
                    llm.add(rule.getId());
                    if (Boolean.TRUE.equals(overrides.get(rule.getId()))) {
                        fields.add(AnalysisLaunchException.field("settings.rules." + rule.getId() + ".enabled",
                                "llm_unavailable", "LLM-правила выполняются только с включёнными проверками LLM"));
                    }
                }
            } else if (Boolean.FALSE.equals(overrides.get(rule.getId()))) {
                disabled.add(rule.getId());
            } else {
                enabled.add(rule.getId());
            }
        }
        if (fields.isEmpty() && enabled.stream().noneMatch(id -> catalogue.stream()
                .anyMatch(rule -> rule.getId().equals(id) && rule.getCheckType() == CheckType.STATIC))) {
            fields.add(AnalysisLaunchException.field("settings.rules", "no_rules_enabled",
                    "Включите хотя бы одно статическое правило"));
        }
        if (!fields.isEmpty()) throw AnalysisLaunchException.invalid(fields);

        var saved = new LinkedHashMap<String, Object>();
        overrides.forEach((id, value) -> saved.put(id, Map.of("enabled", value)));
        var snapshot = new LinkedHashMap<String, Object>();
        snapshot.put("rules", Map.copyOf(saved));
        if (!llmSettings.isEmpty()) snapshot.put("llm", Map.copyOf(llmSettings));
        Llm mode = llmOn ? new Llm(true, Boolean.TRUE.equals(llmSettings.get("consent")), availability.providerKind()) : Llm.OFF;
        return new AnalysisLaunchSettings(Map.copyOf(snapshot), Set.copyOf(enabled),
                List.copyOf(disabled), List.copyOf(llm), mode);
    }

    private static void readLlm(JsonNode llm, List<Map<String, String>> fields, Map<String, Object> result) {
        if (llm.isMissingNode() || llm.isNull()) return;
        if (!llm.isObject()) {
            fields.add(AnalysisLaunchException.field("settings.llm", "invalid_type", "settings.llm должен быть объектом"));
            return;
        }
        for (Iterator<Map.Entry<String, JsonNode>> it = llm.fields(); it.hasNext(); ) {
            var entry = it.next();
            String path = "settings.llm." + entry.getKey();
            JsonNode value = entry.getValue();
            switch (entry.getKey()) {
                case "enabled", "consent" -> {
                    if (value.isBoolean()) result.put(entry.getKey(), value.booleanValue());
                    else fields.add(AnalysisLaunchException.field(path, "invalid_type", "Укажите true или false"));
                }
                case "min_confidence" -> {
                    if (value.isNumber() && value.decimalValue().compareTo(BigDecimal.ZERO) >= 0
                            && value.decimalValue().compareTo(BigDecimal.ONE) <= 0) {
                        result.put("min_confidence", value.decimalValue());
                    } else {
                        fields.add(AnalysisLaunchException.field(path, "out_of_range", "Порог уверенности — число от 0 до 1"));
                    }
                }
                default -> fields.add(AnalysisLaunchException.field(path, "unknown_field",
                        "Поддерживаются enabled, consent и min_confidence"));
            }
        }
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
                        "unknown_field", "Поддерживается только enabled"));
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
