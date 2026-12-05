package ru.ssau.autoreview.service;

import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.data.domain.Sort;
import jakarta.persistence.EntityNotFoundException;
import ru.ssau.autoreview.entity.Project;
import ru.ssau.autoreview.entity.Rule;
import ru.ssau.autoreview.entity.enums.*;
import ru.ssau.autoreview.repository.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CheckSettingsServiceTests {
    final ProjectRepository projects = mock(ProjectRepository.class);
    final RuleRepository rules = mock(RuleRepository.class);
    final CheckSettingsService service = new CheckSettingsService(projects, rules);
    final UUID projectId = UUID.randomUUID(), ownerId = UUID.randomUUID();
    Project project;

    @BeforeEach void setup() {
        project = BeanUtils.instantiateClass(Project.class);
        project.setSettings(new HashMap<>(Map.of("exclude", List.of("legacy/**"))));
        when(projects.findByIdAndOwner_Id(projectId, ownerId)).thenReturn(Optional.of(project));
        when(rules.findAll(any(Sort.class))).thenReturn(List.of(
                rule("SEC-001", RuleCategory.Security, CheckType.STATIC),
                rule("SEC-003", RuleCategory.Security, CheckType.LLM),
                rule("REL-001", RuleCategory.Reliability, CheckType.STATIC)));
    }

    @Test void defaultsAndLlmAreRepresentedHonestly() {
        var response = service.get(projectId, ownerId);
        assertEquals(4, response.categories().size());
        var security = response.categories().getFirst();
        assertTrue(security.enabled());
        assertFalse(security.partial());
        assertFalse(security.rules().get(1).available());
        assertFalse(security.rules().get(1).execution_available());
        assertTrue(security.rules().getFirst().execution_available());
        assertTrue(response.categories().get(1).rules().getFirst().execution_available()); // REL-001
        assertEquals(Map.of("rules", Map.of()), response.settings());
        assertFalse(response.recommendation().isBlank());
    }

    @Test void selectionRoundTripsAndProducesLaunchSettingsWithoutChangingOtherProfileFields() {
        var saved = service.save(projectId, ownerId, Set.of(RuleCategory.Security));
        assertEquals(Map.of("rules", Map.of("REL-001", Map.of("enabled", false))), saved.settings());
        assertEquals(saved, service.get(projectId, ownerId));
        assertEquals(List.of("legacy/**"), project.getSettings().get("exclude"));
        assertFalse(saved.categories().get(1).enabled());
    }

    @Test void rejectsEmptyAndUnavailableSelectionWithoutMutation() {
        var original = project.getSettings();
        assertThrows(IllegalArgumentException.class, () -> service.save(projectId, ownerId, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> service.save(projectId, ownerId, Set.of(RuleCategory.Performance)));
        assertSame(original, project.getSettings());
    }

    @Test void foreignProjectCannotBeReadOrWritten() {
        var stranger = UUID.randomUUID();
        assertThrows(EntityNotFoundException.class, () -> service.get(projectId, stranger));
        assertThrows(EntityNotFoundException.class, () -> service.save(projectId, stranger, Set.of(RuleCategory.Security)));
    }

    @Test void individualRuleOverridesProducePartialCategory() {
        when(rules.findAll(any(Sort.class))).thenReturn(List.of(
                rule("SEC-001", RuleCategory.Security, CheckType.STATIC),
                rule("SEC-004", RuleCategory.Security, CheckType.STATIC)));
        project.setSettings(Map.of("rules", Map.of("SEC-004", Map.of("enabled", false))));
        assertTrue(service.get(projectId, ownerId).categories().getFirst().partial());
    }

    private Rule rule(String id, RuleCategory category, CheckType type) {
        var rule = BeanUtils.instantiateClass(Rule.class);
        rule.setId(id); rule.setTitle(id); rule.setCategory(category); rule.setCheckType(type);
        return rule;
    }
}
