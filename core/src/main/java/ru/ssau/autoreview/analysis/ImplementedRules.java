package ru.ssau.autoreview.analysis;

import java.util.HashSet;
import java.util.Set;

/**
 * Правила, у которых есть реализация в конвейере анализа PR. По этому списку каталог и настройки проверки
 * показывают готовность правила к запуску, а воркер решает, какие включённые правила выполнить.
 */
public final class ImplementedRules {
    public static final Set<String> ALL;

    static {
        var all = new HashSet<String>(SecurityAnalyzer.SUPPORTED_RULES);
        all.addAll(ReliabilityAnalyzer.SUPPORTED_RULES);
        all.addAll(PerformanceAnalyzer.SUPPORTED_RULES);
        all.add(MaintainabilityAnalyzer.RULE_ID);
        all.addAll(AccessibilityAnalyzer.SUPPORTED_RULES);
        ALL = Set.copyOf(all);
    }

    private ImplementedRules() {}

    public static boolean contains(String ruleId) {
        return ALL.contains(ruleId);
    }
}
