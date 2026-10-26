package ru.ssau.autoreview;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import ru.ssau.autoreview.entity.Project;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.service.ProjectSettingsService;
import java.util.UUID;

import jakarta.persistence.EntityNotFoundException;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
@ActiveProfiles("test")
@Tag("postgres")
@Transactional
class ProjectSettingsPersistenceTests {

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ProjectSettingsService settingsService;

    @Test
    void savesAndReadsNestedSettings() {
        User owner = BeanUtils.instantiateClass(User.class);
        owner.setGithubId(
                ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE));
        owner.setLogin("settings-test");

        entityManager.persist(owner);

        Project project = BeanUtils.instantiateClass(Project.class);
        project.setOwner(owner);
        project.setRepoFullName("acme/settings");
        project.setName("Settings test");

        entityManager.persist(project);
        entityManager.flush();

        Map<String, Object> settings = Map.of(
                "rules", Map.of(
                        "SEC-005", Map.of("enabled", false),
                        "MNT-001", Map.of(
                                "thresholds", Map.of(
                                        "low", 10,
                                        "medium", 15))),
                "exclude", List.of("legacy/**"),
                "default_exclude", true,
                "llm", Map.of(
                        "enabled", true,
                        "min_confidence", 0.6,
                        "max_requests", 200),
                "fail_on", "high");

        settingsService.saveSettings(
                project.getId(),
                owner.getId(),
                settings);

        entityManager.flush();
        entityManager.clear();

        Map<String, Object> actual = settingsService.getSettings(
                project.getId(),
                owner.getId());

        assertEquals(settings, actual);
    }

    @Test
    void replacesPreviouslySavedSettings() {
        User owner = BeanUtils.instantiateClass(User.class);
        owner.setGithubId(
                ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE));
        owner.setLogin("settings-update-test");
        entityManager.persist(owner);

        Project project = BeanUtils.instantiateClass(Project.class);
        project.setOwner(owner);
        project.setRepoFullName("acme/settings");
        project.setName("Settings replacement test");
        entityManager.persist(project);
        entityManager.flush();

        Map<String, Object> initialSettings = Map.of(
                "exclude", List.of("legacy/**"),
                "fail_on", "high",
                "llm", Map.of("enabled", true));

        settingsService.saveSettings(
                project.getId(),
                owner.getId(),
                initialSettings);

        entityManager.flush();
        entityManager.clear();

        Map<String, Object> updatedSettings = Map.of(
                "fail_on", "low",
                "llm", Map.of("enabled", false));

        settingsService.saveSettings(
                project.getId(),
                owner.getId(),
                updatedSettings);

        entityManager.flush();
        entityManager.clear();

        Map<String, Object> actual = settingsService.getSettings(
                project.getId(),
                owner.getId());

        assertEquals(updatedSettings, actual);
    }

    @Test
    void savesEmptySettings() {
        Project project = createProject();

        project.setSettings(Map.of("fail_on", "high"));
        entityManager.flush();
        entityManager.clear();

        settingsService.saveSettings(
                project.getId(),
                project.getOwner().getId(),
                Map.of());

        entityManager.flush();
        entityManager.clear();

        Map<String, Object> actual = settingsService.getSettings(
                project.getId(),
                project.getOwner().getId());

        assertEquals(Map.of(), actual);
    }

    @Test
    void rejectsNullSettings() {
        Project project = createProject();

        assertThrows(
                IllegalArgumentException.class,
                () -> settingsService.saveSettings(
                        project.getId(),
                        project.getOwner().getId(),
                        null));
    }

    @Test
    void rejectsMissingProject() {
        UUID missingProjectId = UUID.randomUUID();
        UUID ownerId = createProject().getOwner().getId();

        assertThrows(
                EntityNotFoundException.class,
                () -> settingsService.getSettings(
                        missingProjectId,
                        ownerId));

        assertThrows(
                EntityNotFoundException.class,
                () -> settingsService.saveSettings(
                        missingProjectId,
                        ownerId,
                        Map.of("fail_on", "high")));
    }

    @Test
    void rejectsAccessToAnotherUsersProject() {
        Project project = createProject();
        UUID anotherOwnerId = createProject().getOwner().getId();

        assertThrows(
                EntityNotFoundException.class,
                () -> settingsService.getSettings(
                        project.getId(),
                        anotherOwnerId));

        assertThrows(
                EntityNotFoundException.class,
                () -> settingsService.saveSettings(
                        project.getId(),
                        anotherOwnerId,
                        Map.of("fail_on", "low")));
    }

    private Project createProject() {
        User owner = BeanUtils.instantiateClass(User.class);
        owner.setGithubId(
                ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE));
        owner.setLogin("settings-test");
        entityManager.persist(owner);

        Project project = BeanUtils.instantiateClass(Project.class);
        project.setOwner(owner);
        project.setRepoFullName("acme/settings");
        project.setName("Settings test");
        entityManager.persist(project);

        entityManager.flush();

        return project;
    }
}
