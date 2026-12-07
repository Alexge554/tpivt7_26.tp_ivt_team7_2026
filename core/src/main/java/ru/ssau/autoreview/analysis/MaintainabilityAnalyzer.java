package ru.ssau.autoreview.analysis;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.ssau.autoreview.entity.enums.Severity;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

@Component
public class MaintainabilityAnalyzer {
    public static final String RULE_ID = "MNT-001";

    private static final List<String> BRANCH_ORDER = List.of("if", "&& и ||", "for", "while", "do-while",
            "case", "catch", "?:", "??");
    private static final String RECOMMENDATION = "Используйте ранние возвраты вместо вложенных if, "
            + "вынесите самостоятельные блоки в отдельные методы, замените цепочки if и switch на таблицу "
            + "соответствий (Map, объект-словарь) или полиморфизм.";
    private static final String REACT_RECOMMENDATION = " Вынесите части разметки в дочерние компоненты, "
            + "а вычисления – в хук или функцию вне компонента.";
    private static final String LOOKUP_RECOMMENDATION = "Если это намеренная таблица соответствий, "
            + "её можно заменить на Map или EnumMap либо подавить замечание комментарием.";

    private final int lowThreshold;
    private final int mediumThreshold;
    private final int reactComponentBonus;

    public MaintainabilityAnalyzer(@Value("${autoreview.rules.mnt-001.low-threshold:10}") int lowThreshold,
                                   @Value("${autoreview.rules.mnt-001.medium-threshold:15}") int mediumThreshold,
                                   @Value("${autoreview.rules.mnt-001.react-component-bonus:5}") int reactComponentBonus) {
        if (lowThreshold < 1 || mediumThreshold < lowThreshold || reactComponentBonus < 0) {
            throw new IllegalArgumentException("Invalid MNT-001 complexity thresholds");
        }
        this.lowThreshold = lowThreshold;
        this.mediumThreshold = mediumThreshold;
        this.reactComponentBonus = reactComponentBonus;
    }

    public static boolean supports(String path) {
        String normalized = path.toLowerCase(Locale.ROOT);
        return normalized.endsWith(".java") || normalized.endsWith(".ts") || normalized.endsWith(".tsx");
    }

    public List<Result> analyze(String path, String content) {
        if (!supports(path) || content.isBlank()) return List.of();
        String normalized = path.replace('\\', '/').toLowerCase(Locale.ROOT);
        String absolute = "/" + normalized;
        if (absolute.contains("/generated/") || absolute.contains("/generated-sources/")
                || normalized.endsWith(".generated.ts")) {
            return List.of();
        }

        ComplexitySource source = new ComplexitySource(content);
        boolean java = normalized.endsWith(".java");
        List<ComplexityUnit> units;
        try {
            units = java ? JavaComplexity.analyze(source)
                    : TypeScriptComplexity.analyze(source, normalized.endsWith(".tsx"));
        } catch (LinkageError error) {
            throw new IllegalStateException("Could not load the Tree-sitter parser", error);
        }
        if (source.generated()) return List.of();

        List<Result> results = new ArrayList<>();
        for (ComplexityUnit unit : units) {
            int complexity = 1 + unit.branches().values().stream().mapToInt(Integer::intValue).sum();
            long low = adjustedThreshold(lowThreshold, unit.reactComponent());
            if (complexity > low && !source.suppressed(unit)) {
                long medium = adjustedThreshold(mediumThreshold, unit.reactComponent());
                Severity severity = unit.lookupSwitch() ? Severity.INFO : complexity > medium ? Severity.MEDIUM
                        : Severity.LOW;
                long threshold = severity == Severity.MEDIUM ? medium : low;
                int firstLine = source.line(unit.nameStart());
                results.add(new Result(unit.name(), severity, complexity, firstLine,
                        source.column(unit.nameStart()), source.line(unit.end() - 1), source.snippet(unit),
                        message(unit, java, complexity, threshold), recommendation(unit)));
            }
        }
        return results;
    }

    private long adjustedThreshold(int threshold, boolean reactComponent) {
        return (long) threshold + (reactComponent ? reactComponentBonus : 0);
    }

    private static String message(ComplexityUnit unit, boolean java, int complexity, long threshold) {
        String kind = java ? "метода" : "функции";
        String thresholdLabel = "порог";
        if (unit.reactComponent()) {
            kind = "компонента";
            thresholdLabel = "порог для компонентов React";
        }
        String branches = BRANCH_ORDER.stream()
                .map(branch -> Map.entry(branch, unit.branches().getOrDefault(branch, 0)))
                .filter(entry -> entry.getValue() > 0)
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .map(entry -> entry.getKey() + " " + entry.getValue())
                .collect(Collectors.joining(", "));
        String message = "Цикломатическая сложность %s `%s`: %d (%s %d). Ветвления: %s."
                .formatted(kind, unit.name(), complexity, thresholdLabel, threshold, branches);
        if (unit.lookupSwitch()) {
            String subject = java ? "Метод" : "Функция";
            message += " " + subject + " состоит из одного switch, который возвращает константы "
                    + "(таблица соответствий), поэтому серьёзность понижена до INFO.";
        }
        return message;
    }

    private static String recommendation(ComplexityUnit unit) {
        if (unit.lookupSwitch()) return LOOKUP_RECOMMENDATION;
        return unit.reactComponent() ? RECOMMENDATION + REACT_RECOMMENDATION : RECOMMENDATION;
    }

    public record Result(String name, Severity severity, int complexity, int lineStart, int columnStart,
                         int lineEnd, String snippet, String message, String recommendation) {
    }
}
