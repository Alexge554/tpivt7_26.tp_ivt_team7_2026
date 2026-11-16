package ru.ssau.autoreview.service;

import java.util.HashMap;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.ssau.autoreview.dto.project.ProjectItem;
import ru.ssau.autoreview.entity.Project;
import ru.ssau.autoreview.repository.ProjectRepository;
import ru.ssau.autoreview.repository.UserRepository;

/** Короткая транзакция записи проекта — отдельно от запросов к GitHub в {@link ProjectService}. */
@Component
@RequiredArgsConstructor
public class ProjectWriter {
    private final ProjectRepository projects;
    private final UserRepository users;

    @Transactional
    public ProjectItem insert(UUID userId, String name, String repoFullName) {
        if (projects.existsByOwner_IdAndNameIgnoreCase(userId, name)) throw new ProjectNameTakenException();
        Project project = new Project(null, users.getReferenceById(userId), name, repoFullName,
                new HashMap<>(), null, null, null);
        return ProjectItem.of(projects.saveAndFlush(project));
    }
}
