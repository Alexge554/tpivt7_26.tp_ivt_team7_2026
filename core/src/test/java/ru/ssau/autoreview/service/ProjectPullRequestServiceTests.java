package ru.ssau.autoreview.service;

import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import ru.ssau.autoreview.entity.Project;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.github.GithubPullRequestClient;
import ru.ssau.autoreview.repository.ProjectRepository;
import ru.ssau.autoreview.dto.github.PullRequestList;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProjectPullRequestServiceTests {
    @Test
    void foreignOrMissingProjectNeverCallsGithub() {
        var repository = mock(ProjectRepository.class);
        var github = mock(GithubPullRequestClient.class);
        UUID project = UUID.randomUUID(), user = UUID.randomUUID();
        when(repository.findByIdAndOwner_Id(project, user)).thenReturn(Optional.empty());
        var service = new ProjectPullRequestService(new ProjectAccessService(repository), github);
        assertThrows(EntityNotFoundException.class, () -> service.list(project, user, "query"));
        assertThrows(EntityNotFoundException.class, () -> service.files(project, user, 7));
        assertThrows(EntityNotFoundException.class, () -> service.source(project, user, 7, "a".repeat(40), "Main.java"));
        verifyNoInteractions(github);
    }

    @Test
    void onlyRepositoryBoundToOwnedProjectIsUsed() {
        var repository = mock(ProjectRepository.class);
        var github = mock(GithubPullRequestClient.class);
        UUID projectId = UUID.randomUUID(), userId = UUID.randomUUID();
        var user = BeanUtils.instantiateClass(User.class);
        user.setId(userId); user.setGithubId(42L); user.setLogin("developer");
        var project = BeanUtils.instantiateClass(Project.class);
        project.setOwner(user); project.setRepoFullName("acme/repo");
        when(repository.findByIdAndOwner_Id(projectId, userId)).thenReturn(Optional.of(project));
        var access = new ProjectAccessService.RepositoryAccess("acme/repo", 42, "developer");
        var response = new PullRequestList(java.util.List.of());
        when(github.list(access, "#128")).thenReturn(response);
        var service = new ProjectPullRequestService(new ProjectAccessService(repository), github);
        assertSame(response, service.list(projectId, userId, "#128"));
        service.files(projectId, userId, 7);
        service.source(projectId, userId, 7, "a".repeat(40), "Main.java");
        verify(github).files(access, 7);
        verify(github).source(access, 7, "a".repeat(40), "Main.java");
    }
}
