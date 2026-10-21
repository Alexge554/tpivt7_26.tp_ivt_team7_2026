package ru.ssau.autoreview.service;

import java.util.Map;
import java.util.UUID;

import jakarta.persistence.EntityNotFoundException;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.ssau.autoreview.entity.Project;
import ru.ssau.autoreview.repository.ProjectRepository;

@Service
@RequiredArgsConstructor
public class ProjectSettingsService {

    private final ProjectRepository projectRepository;

    @Transactional(readOnly = true)
    public Map<String, Object> getSettings(
            UUID projectId,
            UUID ownerId
    ) {
        Project project = findOwnedProject(projectId, ownerId);

        return project.getSettings();
    }

    @Transactional
    public void saveSettings(
            UUID projectId,
            UUID ownerId,
            Map<String, Object> settings
    ) {
        if (settings == null) {
            throw new IllegalArgumentException(
                    "Настройки не должны быть null"
            );
        }

        Project project = findOwnedProject(projectId, ownerId);
        project.setSettings(settings);
    }

    private Project findOwnedProject(UUID projectId, UUID ownerId) {
        return projectRepository.findByIdAndOwner_Id(projectId, ownerId)
                .orElseThrow(() -> new EntityNotFoundException(
                        "Проект не найден"
                ));
    }
}
