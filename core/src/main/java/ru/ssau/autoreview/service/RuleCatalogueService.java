package ru.ssau.autoreview.service;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.ssau.autoreview.analysis.ImplementedRules;
import ru.ssau.autoreview.dto.rules.RuleItem;
import ru.ssau.autoreview.dto.rules.RuleList;
import ru.ssau.autoreview.repository.RuleRepository;

@Service
@RequiredArgsConstructor
public class RuleCatalogueService {
    private final RuleRepository rules;

    @Transactional(readOnly = true)
    public RuleList list() {
        return new RuleList(rules.findAll(Sort.by("id")).stream()
                // available: у правила есть реализация в конвейере анализа PR (ImplementedRules).
                .map(rule -> new RuleItem(rule.getId(), rule.getTitle(), rule.getCategory(),
                        rule.getCheckType(), List.of(rule.getPlatforms()), rule.getDefaultSeverity(),
                        rule.isEnabledByDefault(), ImplementedRules.contains(rule.getId())))
                .toList());
    }
}
