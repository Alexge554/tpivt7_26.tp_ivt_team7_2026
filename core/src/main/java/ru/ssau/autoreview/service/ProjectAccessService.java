package ru.ssau.autoreview.service;

import java.util.UUID;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.ssau.autoreview.repository.ProjectRepository;

@Service
@RequiredArgsConstructor
public class ProjectAccessService {
    private final ProjectRepository projects;

    public record RepositoryAccess(String repoFullName, long githubId, String login) {}

    @Transactional(readOnly = true)
    public RepositoryAccess ownedRepository(UUID projectId, UUID userId) {
        var project = projects.findByIdAndOwner_Id(projectId, userId)
                .orElseThrow(() -> new EntityNotFoundException("Проект не найден"));
        var owner = project.getOwner();
        return new RepositoryAccess(project.getRepoFullName(), owner.getGithubId(), owner.getLogin());
    }
}
