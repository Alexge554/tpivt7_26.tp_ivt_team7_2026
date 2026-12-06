package ru.ssau.autoreview.service;

import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import jakarta.persistence.EntityNotFoundException;
import ru.ssau.autoreview.analysis.ImplementedRules;
import ru.ssau.autoreview.entity.Rule;
import ru.ssau.autoreview.entity.enums.CheckType;
import ru.ssau.autoreview.entity.enums.RuleCategory;
import ru.ssau.autoreview.repository.ProjectRepository;
import ru.ssau.autoreview.repository.RuleRepository;

@Service
@RequiredArgsConstructor
public class CheckSettingsService {
    private final ProjectRepository projects;
    private final RuleRepository rules;

    public record Category(RuleCategory id, String title, boolean enabled, boolean partial,
                           List<RuleOption> rules) {}
    public record RuleOption(String code, String title, boolean enabled, boolean available,
                             boolean execution_available) {}
    public record Response(List<Category> categories, Map<String, Object> settings, String recommendation) {}

    @Transactional(readOnly = true)
    public Response get(UUID projectId, UUID ownerId) {
        var project = projects.findByIdAndOwner_Id(projectId, ownerId)
                .orElseThrow(() -> new EntityNotFoundException("Проект не найден"));
        return response(project.getSettings(), rules.findAll(Sort.by("id")));
    }

    @Transactional
    public Response save(UUID projectId, UUID ownerId, Set<RuleCategory> categories) {
        var project = projects.findByIdAndOwner_Id(projectId, ownerId)
                .orElseThrow(() -> new EntityNotFoundException("Проект не найден"));
        if (categories == null || categories.isEmpty() || categories.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Выберите хотя бы одну категорию проверки");
        }
        var catalogue = rules.findAll(Sort.by("id"));
        var overrides = new LinkedHashMap<String, Object>();
        for (var rule : catalogue) {
            if (rule.getCheckType() == CheckType.STATIC && !categories.contains(rule.getCategory())) {
                overrides.put(rule.getId(), Map.of("enabled", false));
            }
        }
        if (catalogue.stream().noneMatch(r -> r.getCheckType() == CheckType.STATIC
                && categories.contains(r.getCategory()))) {
            throw new IllegalArgumentException("В выбранных категориях нет статических правил");
        }
        var updated = new LinkedHashMap<>(project.getSettings());
        updated.put("rules", overrides);
        project.setSettings(updated);
        return response(updated, catalogue);
    }

    private Response response(Map<String, Object> saved, List<Rule> catalogue) {
        var overrides = saved.get("rules") instanceof Map<?, ?> map ? map : Map.of();
        var launchRules = new LinkedHashMap<String, Object>();
        var categories = new ArrayList<Category>();
        for (var category : RuleCategory.values()) {
            var options = catalogue.stream().filter(r -> r.getCategory() == category).map(r -> {
                boolean selectable = r.getCheckType() == CheckType.STATIC;
                var override = overrides.get(r.getId());
                boolean enabled = selectable && !(override instanceof Map<?, ?> value
                        && Boolean.FALSE.equals(value.get("enabled")));
                if (selectable && !enabled) launchRules.put(r.getId(), Map.of("enabled", false));
                // available — правило можно выбрать; execution_available — у него есть реализация в анализе PR.
                return new RuleOption(r.getId(), r.getTitle(), enabled, selectable,
                        selectable && ImplementedRules.contains(r.getId()));
            }).toList();
            long selected = options.stream().filter(RuleOption::enabled).count();
            long selectable = options.stream().filter(RuleOption::available).count();
            categories.add(new Category(category, title(category), selected > 0,
                    selected > 0 && selected < selectable, options));
        }
        return new Response(List.copyOf(categories), Map.of("rules", Map.copyOf(launchRules)),
                "Рекомендуем включить все четыре категории: безопасность, надёжность, производительность "
                + "и сопровождаемость дополняют друг друга. Отключайте категории только для целевой проверки. "
                + "Правила SEC-003 и REL-002 выполняются, только если включены проверки с LLM.");
    }

    private String title(RuleCategory category) {
        return switch (category) {
            case Security -> "Безопасность";
            case Reliability -> "Надёжность";
            case Performance -> "Производительность";
            case Maintainability -> "Сопровождаемость";
        };
    }
}
